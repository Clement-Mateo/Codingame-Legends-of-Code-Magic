package locm.combat.search;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.combat.evaluation.CombatScore;
import locm.combat.rules.TurnTransition;
import locm.combat.evaluation.ThreatEvaluator;
import locm.draft.DraftEvaluator;
import locm.draft.DraftState;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Compare notre tour, la réponse adverse, puis notre prochain tour. */
public final class CombatPlanner {
    public static final int MAX_DEPTH = 3;
    private static final int FINALISTS = 15;
    private static final int DEEP_FINALISTS = 6;
    private static final int DECIMATE = 151;
    private final TurnSearch turnSearch = new TurnSearch();
    private final TurnTransition turns = new TurnTransition();
    private final ThreatEvaluator threats = new ThreatEvaluator();
    private final OpponentModel hidden = new OpponentModel();

    public BattleDecision choose(GameState position, DraftState draft, SearchBudget budget) {
        List<TurnPlan> plans;
        long initialPhase = budget.splitPhase(3);
        try {
            plans = turnSearch.find(position, 7, FINALISTS, budget, 600, true);
        } finally {
            budget.restorePhase(initialPhase);
        }
        if (plans.size() == 1 && plans.get(0).actions().isEmpty()
                && plans.get(0).score().outcome() == 0 && budget.truncatedTurns() > 0) {
            plans = List.of(turnSearch.summonFallback(plans.get(0)));
        }
        if (plans.get(0).score().outcome() > 0) {
            TurnPlan win = turnSearch.keepIdleChargesInHand(position, plans.get(0));
            if (win.end().winner() == position.active()) {
                return decision(List.of(unprojected(win)), budget, "");
            }
        }
        plans = plans.stream().map(turnSearch::finishFreeAttacks).toList();
        long developmentPhase = budget.splitPhase(12);
        TurnPlan development;
        try {
            development = turnSearch.splitDevelopment(position, plans, budget);
        } finally {
            budget.restorePhase(developmentPhase);
        }
        if (development != null) {
            plans = new ArrayList<>(plans);
            plans.add(1, development);
        }
        for (TurnPlan plan : plans) {
            TurnPlan alternative = turnSearch.preserveDrain(position, plan, budget);
            if (alternative != null && plans.stream().noneMatch(existing ->
                    PositionKey.of(existing.end()).equals(PositionKey.of(alternative.end())))) {
                plans = new ArrayList<>(plans);
                plans.add(1, alternative);
                break;
            }
        }
        List<TurnPlan> reserved = plans.stream().map(plan -> turnSearch.keepIdleChargesInHand(position, plan))
                .map(plan -> turnSearch.stripLargeWard(position, plan)).toList();
        if (!reserved.equals(plans)) {
            Set<List<Action>> distinct = new HashSet<>();
            plans = reserved.stream().filter(plan -> distinct.add(plan.actions())).toList();
        }
        for (TurnPlan plan : plans) {
            if (plan.score().outcome() > 0) {
                return decision(List.of(unprojected(plan)), budget, "");
            }
        }
        long tradePhase = budget.splitPhase(8);
        List<TurnPlan> trades;
        try {
            trades = turnSearch.freeChargeTrades(plans, budget);
            if (!trades.isEmpty()) {
                Set<PositionKey> positions = new HashSet<>();
                plans.forEach(plan -> positions.add(PositionKey.of(plan.end())));
                List<TurnPlan> expanded = new ArrayList<>(plans);
                trades.stream().filter(plan -> positions.add(PositionKey.of(plan.end())))
                        .forEach(plan -> expanded.add(1, plan));
                plans = expanded;
            }
        } finally {
            budget.restorePhase(tradePhase);
        }
        HiddenScenario visible = hidden.visible(position);
        Set<Integer> waitingForPair = waitingForPair(position, draft);
        List<PlanAssessment> assessments = new ArrayList<>(plans.size());
        var visibleReplies = new IdentityHashMap<TurnPlan, Replies>();
        long visiblePhase = budget.splitPhase(2);
        try {
            for (int index = 0; index < plans.size(); index++) {
                TurnPlan plan = plans.get(index);
                if (budget.expired()) {
                    assessments.add(unprojected(plan));
                    continue;
                }
                long phase = budget.splitPhase(plans.size() - index);
                Projection projection;
                try {
                    Replies replies = screen(plan, visible, budget, 48, 64);
                    visibleReplies.put(plan, replies);
                    projection = project(replies, budget, false, false);
                } finally {
                    budget.restorePhase(phase);
                }
                assessments.add(assess(position, plan, projection, waitingForPair));
            }
        } finally {
            budget.restorePhase(visiblePhase);
        }

        assessments.sort(this::compare);
        // Approfondir les plans les mieux classes apres le controle visible.
        var shortlist = new ArrayList<>(assessments.stream()
                .filter(plan -> plan.depth() >= 2 && !plan.firstReplyLethal() && plan.score().outcome() == 0)
                .limit(DEEP_FINALISTS).toList());
        if (shortlist.size() == DEEP_FINALISTS && shortlist.stream().noneMatch(this::protects)) {
            assessments.stream().filter(plan -> plan.depth() >= 2 && !plan.firstReplyLethal()
                    && plan.score().outcome() == 0 && protects(plan)).findFirst()
                    .ifPresent(plan -> shortlist.set(DEEP_FINALISTS - 1, plan));
        }
        for (TurnPlan trade : trades) {
            if (shortlist.size() < DEEP_FINALISTS || shortlist.stream().anyMatch(plan -> plan.plan() == trade)) {
                continue;
            }
            // Garder une variante tactique meme si son evaluation apres la seule riposte est basse.
            for (PlanAssessment assessment : assessments) {
                if (assessment.plan() == trade && assessment.depth() >= 2 && assessment.score().outcome() == 0
                        && !assessment.firstReplyLethal()) {
                    for (int slot = shortlist.size() - 1; slot >= 0; slot--) {
                        PlanAssessment replaced = shortlist.get(slot);
                        if (!protects(replaced) && !trades.contains(replaced.plan())) {
                            shortlist.set(slot, assessment);
                            break;
                        }
                    }
                    break;
                }
            }
        }
        for (int index = 0; index < shortlist.size() && !budget.expired(); index++) {
            PlanAssessment candidate = shortlist.get(index);
            long phase = budget.splitPhase(shortlist.size() - index + (draft.picks() > 0 ? 2 : 0));
            try {
                Replies replies = visibleReplies.get(candidate.plan());
                if (candidate.lethalInconclusive() || replies.search().truncated()) {
                    long retryPhase = budget.splitPhase(2);
                    try {
                        Replies retry = screen(candidate.plan(), visible, budget, 84, 192);
                        if (retry.search().lethal() == TacticalLethal.Status.FOUND
                                || (candidate.lethalInconclusive()
                                    && retry.search().lethal() == TacticalLethal.Status.IMPOSSIBLE)
                                || !retry.search().truncated()
                                || retry.search().plans().get(0).score().compareTo(
                                        replies.search().plans().get(0).score()) < 0) {
                            replies = retry;
                        }
                    } finally {
                        budget.restorePhase(retryPhase);
                    }
                }
                Projection projection = project(replies, budget, true, true);
                assessments.set(assessments.indexOf(candidate),
                        assess(position, candidate.plan(), projection, waitingForPair));
            } finally {
                budget.restorePhase(phase);
            }
        }

        assessments.sort(this::compare);
        String hiddenComparison = "";
        if (draft.picks() > 0 && !budget.expired()) {
            hiddenComparison = refineWithHiddenCards(assessments, hidden.sampled(position, draft), budget,
                    position.ally().health <= 12 ? 4 : 3);
        }
        return decision(assessments, budget, hiddenComparison);
    }

    private boolean protects(PlanAssessment plan) {
        return plan.plan().family() == PlanFamily.PROTECTION;
    }

    private BattleDecision decision(List<PlanAssessment> assessments, SearchBudget budget,
                                    String hiddenComparison) {
        PlanAssessment chosen = assessments.get(0);
        return new BattleDecision(chosen, List.copyOf(assessments), chosen.depth(),
                budget.nodes(), budget.truncations(), budget.elapsedMillis(), budget.cutoff(), hiddenComparison);
    }

    private PlanAssessment unprojected(TurnPlan plan) {
        return new PlanAssessment(plan, plan.score(), List.of(), false, plan.end().winner() < 0, false, plan.score(), 1,
                plan.score().board(), 0, -1);
    }

    private record Projection(ScenarioResult result, CombatScore immediate, TacticalLethal.Status lethal, int depth,
                              int unansweredLosses, int cheapLoss) {}

    private record Replies(HiddenScenario scenario, TurnPlan root, TurnSearch.Result search) {}

    private Replies screen(TurnPlan plan, HiddenScenario scenario, SearchBudget budget,
                           int allowance, int lethalAllowance) {
        GameState end = scenario.prepare(plan.end());
        TurnPlan root = new TurnPlan(end, plan.actions(), plan.score(), plan.family());
        GameState response = end.winner() >= 0 ? end : turns.next(end, scenario.drawsForNext(end));
        return new Replies(scenario, root,
                turnSearch.search(response, 3, 2, budget, allowance, false, lethalAllowance));
    }

    private Projection project(Replies screened, SearchBudget budget, boolean deepen, boolean cheapTrade) {
        HiddenScenario scenario = screened.scenario();
        TurnPlan root = screened.root();
        GameState end = root.end();
        TurnSearch.Result replies = screened.search();
        List<TurnPlan> alternatives = replies.plans();
        int cheapLoss = 0;
        if (cheapTrade && alternatives.get(0).score().outcome() == 0 && !budget.expired()) {
            long phase = budget.splitPhase(4);
            try {
                GameState response = turns.next(end, scenario.drawsForNext(end));
                TurnPlan trade = turnSearch.cheapKnockout(response, budget);
                if (trade != null) {
                    for (Action attack : trade.actions()) {
                        if (attack.target() != Action.HERO) {
                            cheapLoss = response.defender().creature(attack.target()).attack()
                                    - response.actor().creature(attack.source()).attack();
                        }
                    }
                    PositionKey key = PositionKey.of(trade.end());
                    if (alternatives.stream().noneMatch(reply -> key.equals(PositionKey.of(reply.end())))) {
                        alternatives = new ArrayList<>(alternatives);
                        alternatives.add(0, trade);
                    }
                }
            } finally {
                budget.restorePhase(phase);
            }
        }
        TurnPlan worstImmediate = alternatives.stream().min((a, b) -> a.score().compareTo(b.score())).orElseThrow();
        int unansweredLosses = 0;
        for (TurnPlan reply : alternatives) {
            long lost = end.ally().board.stream().filter(CreatureState::summoned)
                    .filter(creature -> reply.end().ally().board.stream().noneMatch(c -> c.id() == creature.id())).count();
            long traded = end.enemy().board.stream()
                    .filter(creature -> reply.end().enemy().board.stream().noneMatch(c -> c.id() == creature.id())).count();
            unansweredLosses = Math.max(unansweredLosses, (int) (lost - traded));
        }
        SearchLine worst = null;
        boolean complete = deepen;
        for (int index = 0; deepen && index < alternatives.size(); index++) {
            TurnPlan reply = alternatives.get(index);
            SearchLine line = new SearchLine(reply.score(), reply, null);
            if (reply.end().winner() < 0) {
                GameState nextTurn = turns.next(reply.end(), scenario.drawsForNext(reply.end()));
                if (budget.expired() && nextTurn.winner() < 0) {
                    complete = false;
                    break;
                }
                long replyPhase = budget.splitPhase(alternatives.size() - index);
                TurnPlan next;
                try {
                    next = turnSearch.find(nextTurn, 2, 1, budget, 60).get(0);
                } finally {
                    budget.restorePhase(replyPhase);
                }
                line = new SearchLine(next.score(), reply, new SearchLine(next.score(), next, null));
            }
            if (worst == null || line.score().compareTo(worst.score()) < 0) {
                worst = line;
            }
        }
        int depth = 2;
        if (complete || worstImmediate.end().winner() >= 0) {
            depth = MAX_DEPTH;
        }
        if (!complete || worst == null) {
            worst = new SearchLine(worstImmediate.score(), worstImmediate, null);
        }
        SearchLine line = new SearchLine(worst.score(), root, worst);
        return new Projection(new ScenarioResult(scenario, line), worstImmediate.score(), replies.lethal(), depth,
                unansweredLosses, cheapLoss);
    }

    private PlanAssessment assess(GameState position, TurnPlan plan, Projection visible, Set<Integer> waitingForPair) {
        CombatScore projected = visible.result().line().score();
        CombatScore immediate = visible.immediate();
        boolean lethal = visible.depth() >= 2 && immediate.outcome() < 0;
        boolean earlyDecimate = usesDecimateEarly(position, plan);
        GameState end = plan.end();
        int faceHealth = Math.max(0, end.ally().health - threats.nextAttack(end.enemy(), end.ally()));
        int boardPenalty = 0;
        if (lethal) {
            projected = immediate;
        } else if (projected.outcome() == 0) {
            int immediateBoard = immediate.outcome() == 0 ? immediate.board() : plan.score().board();
            int board = (2 * plan.score().board() + 3 * immediateBoard + 2 * projected.board()) / 7;
            boolean alternativeSummon = position.ally().hand.stream().filter(card ->
                    card.definition().type() == CardType.CREATURE && card.definition().cost() <= position.ally().mana)
                    .limit(2).count() == 2;
            boardPenalty = (alternativeSummon ? 7 * visible.unansweredLosses() + strandedMana(plan) : 0)
                    + tacticalCost(position, plan, waitingForPair) + visible.cheapLoss();
            int safety = Math.min(projected.safety(), faceHealth <= 6 ? -2 : faceHealth <= 9 ? -1 : 0);
            projected = new CombatScore(0, 0, safety, board - boardPenalty, projected.pressure());
        }
        return new PlanAssessment(plan, projected, List.of(visible.result()), lethal,
                visible.lethal() == TacticalLethal.Status.INCONCLUSIVE, earlyDecimate, immediate, visible.depth(),
                projected.board(), boardPenalty, faceHealth);
    }

    private int strandedMana(TurnPlan plan) {
        PlayerState end = plan.end().ally();
        if (end.mana == 0 || plan.actions().stream().filter(action -> action.type() != ActionType.ATTACK).count() != 1
                || plan.actions().stream().noneMatch(action -> action.type() == ActionType.SUMMON)
                || end.hand.stream().anyMatch(card -> card.definition().cost() > 0
                        && card.definition().cost() <= end.mana)) {
            return 0;
        }
        return Math.min(2, end.mana);
    }

    private String refineWithHiddenCards(List<PlanAssessment> assessments, HiddenScenario scenario,
                                       SearchBudget budget, int maxCandidates) {
        int count = 0;
        while (count < Math.min(maxCandidates, assessments.size())) {
            PlanAssessment plan = assessments.get(count);
            if (plan.score().outcome() != 0 || plan.depth() < 2) {
                break;
            }
            count++;
        }
        if (count < 2) {
            return "";
        }
        List<PlanAssessment> adjusted = new ArrayList<>(count);
        for (int index = 0; index < count && !budget.expired(); index++) {
            PlanAssessment visible = assessments.get(index);
            long phase = budget.splitPhase(count - index);
            Projection sample;
            try {
                Replies replies = screen(visible.plan(), scenario, budget, 40, 96);
                if (budget.expired() && replies.search().lethal() != TacticalLethal.Status.FOUND) {
                    break;
                }
                sample = project(replies, budget, visible.depth() == MAX_DEPTH, false);
            } finally {
                budget.restorePhase(phase);
            }
            CombatScore score = visible.score();
            CombatScore seen = sample.result().line().score();
            int board = score.board();
            if (seen.outcome() < 0) {
                board -= 16;
            } else if (seen.outcome() == 0) {
                int visibleBoard = sample.depth() == MAX_DEPTH
                        ? visible.scenarios().get(0).line().score().board() : visible.visibleReply().board();
                board += Math.max(-12, Math.min(8, (seen.board() - visibleBoard) / 4));
            }
            var blended = new CombatScore(0, 0, score.safety(), board, score.pressure());
            adjusted.add(new PlanAssessment(visible.plan(), blended, List.of(visible.scenarios().get(0), sample.result()),
                    visible.firstReplyLethal(), visible.lethalInconclusive(), visible.earlyDecimate(),
                    visible.visibleReply(), visible.depth(), visible.visibleBoard(), visible.boardPenalty(), visible.faceHealth()));
        }
        if (adjusted.size() < count) {
            return "incomplete (" + adjusted.size() + "/" + count + ", classement visible)";
        }
        adjusted.sort(this::compare);
        assessments.subList(0, count).clear();
        assessments.addAll(0, adjusted);
        return "comparee (" + count + "/" + count + ", classement ajuste)";
    }

    private int compare(PlanAssessment first, PlanAssessment second) {
        int proven = Boolean.compare(first.firstReplyLethal(), second.firstReplyLethal());
        if (proven != 0) {
            return proven;
        }
        int depth = Boolean.compare(first.depth() < 2, second.depth() < 2);
        if (depth != 0) {
            return depth;
        }
        if (first.score().outcome() >= 0 && second.score().outcome() >= 0) {
            int safety = Integer.compare(second.score().safety(), first.score().safety());
            if (safety != 0) {
                return safety;
            }
            int reserve = Boolean.compare(first.earlyDecimate(), second.earlyDecimate());
            if (reserve != 0) {
                return reserve;
            }
        }
        int score = second.score().compareTo(first.score());
        if (score != 0) {
            return score;
        }
        int certainty = Boolean.compare(first.lethalInconclusive(), second.lethalInconclusive());
        return certainty != 0 ? certainty : second.plan().score().compareTo(first.plan().score());
    }

    private Set<Integer> waitingForPair(GameState position, DraftState draft) {
        if (draft.picks() == 0) {
            return Set.of();
        }
        List<CardDefinition> remaining = position.ally().deck == 0 ? List.of() : draft.remainingDeck();
        var waiting = new HashSet<Integer>();
        for (var instance : position.ally().hand) {
            var card = instance.definition();
            boolean green = card.type() == CardType.GREEN;
            boolean available = position.ally().hand.stream().anyMatch(other -> green
                    ? DraftEvaluator.greenSynergy(other.definition(), card) > 0
                    : DraftEvaluator.greenSynergy(card, other.definition()) > 0);
            if ((green && available) || (!available && remaining.stream().anyMatch(partner -> green
                    ? DraftEvaluator.greenSynergy(partner, card) > 0
                    : DraftEvaluator.greenSynergy(card, partner) > 0))) {
                waiting.add(instance.id());
            }
        }
        return waiting;
    }

    private int tacticalCost(GameState position, TurnPlan plan, Set<Integer> waitingForPair) {
        int cost = 0;
        boolean develops = plan.actions().stream().anyMatch(action -> action.type() == ActionType.SUMMON);
        boolean canDevelop = position.ally().board.size() < PlayerState.BOARD_LIMIT
                && position.ally().hand.stream().anyMatch(card -> card.definition().type() == CardType.CREATURE
                        && card.definition().cost() <= position.ally().mana);
        for (Action action : plan.actions()) {
            if (action.type() == ActionType.SUMMON) {
                var summoned = position.ally().card(action.source()).definition();
                if (summoned.has(Ability.LETHAL) && plan.end().ally().board.stream().anyMatch(target ->
                        target.id() == action.source() && !target.attacked() && !target.has(Ability.CHARGE)
                                && !target.has(Ability.WARD)
                                && (!plan.end().ally().hasGuard() || target.has(Ability.GUARD))
                                && plan.end().enemy().board.stream().anyMatch(enemy -> enemy.attack() <= 2
                                        && enemy.defense() <= 2 && enemy.attack() >= target.defense())
                                && target.attack() > 0 && plan.end().enemy().board.stream().anyMatch(enemy ->
                                        enemy.defense() > target.attack() && !enemy.has(Ability.WARD)))
                        && plan.end().ally().hand.stream().anyMatch(card -> card.definition().type() == CardType.CREATURE
                                && Math.abs(card.definition().cost() - summoned.cost()) <= 1
                                && card.definition().cost() <= position.ally().mana
                                && !card.definition().has(Ability.LETHAL))) {
                    cost += 14;
                }
                if (summoned.has(Ability.CHARGE) && plan.end().ally().hand.stream().anyMatch(alternative ->
                        alternative.definition().type() == CardType.CREATURE
                        && !alternative.definition().has(Ability.CHARGE)
                        && alternative.definition().cost() <= summoned.cost())
                        && plan.actions().stream().noneMatch(hit -> hit.type() == ActionType.ATTACK
                            && hit.source() == action.source() && hit.target() != Action.HERO
                            && plan.end().enemy().board.stream().noneMatch(target -> target.id() == hit.target()))) {
                    cost += 6;
                }
            }
            if ((action.type() == ActionType.SUMMON || action.type() == ActionType.USE)
                    && waitingForPair.contains(action.source())) {
                var card = position.ally().card(action.source()).definition();
                boolean completesPair = false;
                if (card.type() == CardType.GREEN) {
                    for (var target : position.ally().board) {
                        if (target.id() == action.target() && DraftEvaluator.greenSynergy(
                                target.attack(), target.defense(), target.abilities(), card) > 0) {
                            completesPair = true;
                            break;
                        }
                    }
                    completesPair |= position.ally().hand.stream().anyMatch(target ->
                            target.id() == action.target() && DraftEvaluator.greenSynergy(target.definition(), card) > 0);
                }
                if (!completesPair) {
                    cost += 5;
                }
            }
            if (action.type() == ActionType.ATTACK && action.target() != Action.HERO
                    && position.ally().board.size() < PlayerState.BOARD_LIMIT) {
                cost += sacrificeCost(position, plan.end(), action);
            }
            if (action.type() != ActionType.USE || action.target() == Action.HERO) {
                continue;
            }
            var item = position.ally().card(action.source()).definition();
            if (item.type() == CardType.GREEN) {
                if (item.has(Ability.DRAIN) || item.has(Ability.BREAKTHROUGH)) {
                    for (CreatureState target : plan.end().ally().board) {
                        if (target.id() == action.target()) {
                            int baseAttack = target.attack() - item.attack();
                            if ((canDevelop && !develops) || plan.end().ally().hand.stream().anyMatch(card ->
                                    card.definition().type() == CardType.CREATURE && card.definition().attack() >= 5)) {
                                cost += 8 * Math.max(0, 5 - baseAttack);
                            }
                            break;
                        }
                    }
                }
                continue;
            }
            CreatureState target = position.enemy().creature(action.target());
            if (item.type() == CardType.RED && item.number() != DECIMATE && item.defense() < 0 && !develops && canDevelop
                    && position.ally().health >= 20 && target.attack() <= 2
                    && !target.has(Ability.LETHAL) && !target.has(Ability.DRAIN)) {
                cost += 6;
            }
        }
        return cost;
    }

    private boolean usesDecimateEarly(GameState position, TurnPlan plan) {
        for (Action action : plan.actions()) {
            if (action.type() == ActionType.USE && action.target() != Action.HERO
                    && position.ally().card(action.source()).definition().number() == DECIMATE) {
                CreatureState target = position.enemy().creature(action.target());
                if (target.cost() < 6 || cleanAlternative(position, target)) {
                    return true;
                }
            }
        }
        return false;
    }

    private int sacrificeCost(GameState start, GameState end, Action action) {
        if (end.ally().board.stream().anyMatch(creature -> creature.id() == action.source())
                || end.enemy().board.stream().noneMatch(creature -> creature.id() == action.target())
                || start.enemy().creature(action.target()).has(Ability.WARD)) {
            return 0;
        }
        for (CreatureState attacker : start.ally().board) {
            if (attacker.id() == action.source() && !attacker.has(Ability.DRAIN)
                    && !attacker.has(Ability.BREAKTHROUGH)) {
                return Math.min(8, attacker.attack() + attacker.defense() + 1);
            }
        }
        return 0;
    }

    private boolean cleanAlternative(GameState position, CreatureState target) {
        if (target.has(Ability.WARD) || (!target.has(Ability.GUARD) && position.enemy().hasGuard())) {
            return false;
        }
        if (position.ally().board.size() < PlayerState.BOARD_LIMIT
                && position.ally().hand.stream().anyMatch(instance -> {
                    var card = instance.definition();
                    return card.type() == CardType.CREATURE && card.cost() <= position.ally().mana
                            && card.attack() > 0 && card.has(Ability.CHARGE) && card.has(Ability.LETHAL);
                })) {
            return true;
        }
        return position.ally().board.stream().anyMatch(creature -> creature.ready() && creature.attack() > 0
                && (creature.has(Ability.LETHAL)
                    || (creature.attack() >= target.defense()
                        && (creature.has(Ability.WARD) || (target.attack() < creature.defense()
                            && (target.attack() == 0 || !target.has(Ability.LETHAL)))))));
    }
}
