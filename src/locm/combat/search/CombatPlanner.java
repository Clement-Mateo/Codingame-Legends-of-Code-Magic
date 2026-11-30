package locm.combat.search;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.combat.evaluation.CombatScore;
import locm.combat.rules.TurnTransition;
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
    private static final int DECIMATE = 151;
    private final TurnSearch turnSearch = new TurnSearch();
    private final TurnTransition turns = new TurnTransition();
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
            return decision(List.of(unprojected(plans.get(0))), budget);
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
        HiddenScenario visible = hidden.visible(position);
        Set<Integer> waitingForPair = waitingForPair(position, draft);
        List<PlanAssessment> assessments = new ArrayList<>(plans.size());
        for (int index = 0; index < plans.size(); index++) {
            TurnPlan plan = plans.get(index);
            if (budget.expired()) {
                assessments.add(unprojected(plan));
                continue;
            }
            long phase = budget.splitPhase(plans.size() - index + (draft.picks() == 0 ? 0 : 2));
            Projection projection;
            try {
                projection = project(plan, visible, budget, false);
            } finally {
                budget.restorePhase(phase);
            }
            assessments.add(assess(position, plan, projection, waitingForPair));
        }

        if (draft.picks() > 0 && !budget.expired()
                && assessments.stream().allMatch(assessment -> assessment.depth() == MAX_DEPTH)) {
            refineWithHiddenCards(assessments, hidden.sampled(position, draft), budget);
        }
        assessments.sort(this::compare);
        return decision(assessments, budget);
    }

    private BattleDecision decision(List<PlanAssessment> assessments, SearchBudget budget) {
        PlanAssessment chosen = assessments.get(0);
        return new BattleDecision(chosen, List.copyOf(assessments), chosen.depth(),
                budget.nodes(), budget.truncatedTurns(), budget.elapsedMillis(), budget.cutoff());
    }

    private PlanAssessment unprojected(TurnPlan plan) {
        return new PlanAssessment(plan, plan.score(), List.of(), false, false, false, plan.score(), 1);
    }

    private record Projection(ScenarioResult result, CombatScore immediate, TacticalLethal.Status lethal, int depth,
                              int unansweredLosses) {}

    private Projection project(TurnPlan plan, HiddenScenario scenario, SearchBudget budget, boolean sampled) {
        GameState end = scenario.prepare(plan.end());
        TurnPlan root = new TurnPlan(end, plan.actions(), plan.score(), plan.family());
        if (end.winner() >= 0) {
            return new Projection(new ScenarioResult(scenario, new SearchLine(plan.score(), root, null)),
                    plan.score(), TacticalLethal.Status.IMPOSSIBLE, MAX_DEPTH, 0);
        }
        GameState response = turns.next(end, scenario.drawsForNext(end));
        if (budget.expired() && response.winner() < 0) {
            return new Projection(new ScenarioResult(scenario, new SearchLine(plan.score(), root, null)),
                    plan.score(), TacticalLethal.Status.INCONCLUSIVE, 1, 0);
        }

        // Garder une riposte de plus pour le scénario visible, prioritaire sur le tirage hypothétique.
        long phase = budget.splitPhase(3);
        TurnSearch.Result replies;
        try {
            replies = turnSearch.search(response, sampled ? 2 : 3, sampled ? 1 : 2, budget,
                    sampled ? 40 : 84, false);
        } finally {
            budget.restorePhase(phase);
        }
        TurnPlan worstImmediate = replies.plans().get(0);
        int unansweredLosses = 0;
        for (TurnPlan reply : replies.plans()) {
            long lost = end.ally().board.stream().filter(CreatureState::summoned)
                    .filter(creature -> reply.end().ally().board.stream().noneMatch(c -> c.id() == creature.id())).count();
            long traded = end.enemy().board.stream()
                    .filter(creature -> reply.end().enemy().board.stream().noneMatch(c -> c.id() == creature.id())).count();
            unansweredLosses = Math.max(unansweredLosses, (int) (lost - traded));
        }
        SearchLine worst = null;
        for (int index = 0; index < replies.plans().size(); index++) {
            TurnPlan reply = replies.plans().get(index);
            SearchLine line = new SearchLine(reply.score(), reply, null);
            if (reply.end().winner() < 0) {
                GameState nextTurn = turns.next(reply.end(), scenario.drawsForNext(reply.end()));
                if (budget.expired() && nextTurn.winner() < 0) {
                    continue;
                }
                long replyPhase = budget.splitPhase(replies.plans().size() - index);
                TurnPlan next;
                try {
                    next = turnSearch.find(nextTurn, 2, 1, budget, sampled ? 32 : 60).get(0);
                } finally {
                    budget.restorePhase(replyPhase);
                }
                line = new SearchLine(next.score(), reply, new SearchLine(next.score(), next, null));
            }
            if (worst == null || line.score().compareTo(worst.score()) < 0) {
                worst = line;
            }
        }
        int depth = MAX_DEPTH;
        if (worst == null) {
            depth = 2;
            worst = new SearchLine(worstImmediate.score(), worstImmediate, null);
        }
        SearchLine line = new SearchLine(worst.score(), root, worst);
        return new Projection(new ScenarioResult(scenario, line), worstImmediate.score(), replies.lethal(), depth,
                unansweredLosses);
    }

    private PlanAssessment assess(GameState position, TurnPlan plan, Projection visible, Set<Integer> waitingForPair) {
        CombatScore projected = visible.result().line().score();
        CombatScore immediate = visible.immediate();
        boolean lethal = visible.depth() >= 2 && immediate.outcome() < 0;
        boolean earlyDecimate = usesDecimateEarly(position, plan);
        if (lethal) {
            projected = immediate;
        } else if (projected.outcome() == 0) {
            int immediateBoard = immediate.outcome() == 0 ? immediate.board() : plan.score().board();
            int board = (2 * plan.score().board() + 3 * immediateBoard + 2 * projected.board()) / 7;
            boolean alternativeSummon = position.ally().hand.stream().filter(card ->
                    card.definition().type() == CardType.CREATURE && card.definition().cost() <= position.ally().mana)
                    .limit(2).count() == 2;
            projected = new CombatScore(0, 0, projected.safety(),
                    board - (alternativeSummon ? 7 * visible.unansweredLosses() + strandedMana(plan) : 0)
                            - tacticalCost(position, plan, waitingForPair), projected.pressure());
        }
        return new PlanAssessment(plan, projected, List.of(visible.result()), lethal,
                visible.lethal() == TacticalLethal.Status.INCONCLUSIVE, earlyDecimate, immediate, visible.depth());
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

    private void refineWithHiddenCards(List<PlanAssessment> assessments, HiddenScenario scenario, SearchBudget budget) {
        List<PlanAssessment> refined = new ArrayList<>(assessments.size());
        for (int index = 0; index < assessments.size(); index++) {
            PlanAssessment visible = assessments.get(index);
            if (visible.score().outcome() != 0) {
                refined.add(visible);
                continue;
            }
            if (budget.expired()) {
                return;
            }
            long phase = budget.splitPhase(assessments.size() - index);
            Projection sample;
            try {
                sample = project(visible.plan(), scenario, budget, true);
            } finally {
                budget.restorePhase(phase);
            }
            if (sample.depth() < MAX_DEPTH) {
                return;
            }
            CombatScore score = visible.score();
            CombatScore seen = sample.result().line().score();
            int board = score.board();
            if (seen.outcome() < 0) {
                board -= 16;
            } else if (seen.outcome() == 0) {
                int visibleBoard = visible.scenarios().get(0).line().score().board();
                board += Math.max(-12, Math.min(8, (seen.board() - visibleBoard) / 4));
            }
            var blended = new CombatScore(0, 0, score.safety(), board, score.pressure());
            refined.add(new PlanAssessment(visible.plan(), blended, List.of(visible.scenarios().get(0), sample.result()),
                    visible.firstReplyLethal(), visible.lethalInconclusive(), visible.earlyDecimate(),
                    visible.visibleReply(), visible.depth()));
        }
        assessments.clear();
        assessments.addAll(refined);
    }

    private int compare(PlanAssessment first, PlanAssessment second) {
        int proven = Boolean.compare(first.firstReplyLethal(), second.firstReplyLethal());
        if (proven != 0) {
            return proven;
        }
        int depth = Integer.compare(second.depth(), first.depth());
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
