package locm.combat.search;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.combat.evaluation.CombatScore;
import locm.combat.evaluation.PositionEvaluator;
import locm.combat.rules.ActionSimulator;
import locm.combat.rules.LegalActionGenerator;
import locm.model.Ability;
import locm.model.CreatureState;
import locm.model.CardDefinition;
import locm.model.CardType;
import locm.model.PlayerState;
import locm.model.GameState;

/** Explore l'ordre des actions par recherche en faisceau : à chaque étape on garde les meilleures positions. */
public final class TurnSearch {
    record Result(List<TurnPlan> plans, TacticalLethal.Status lethal, boolean truncated) {}
    private final LegalActionGenerator legal = new LegalActionGenerator();
    private final ActionSimulator simulator = new ActionSimulator();
    private final PositionEvaluator evaluator = new PositionEvaluator();
    private final TacticalLethal tactical = new TacticalLethal();

    private TurnPlan pass(GameState state) {
        return new TurnPlan(state, List.of(), evaluator.evaluate(state));
    }

    TurnPlan summonFallback(TurnPlan pass) {
        GameState start = pass.end();
        TurnPlan best = null;
        for (Action summon : legal.generate(start)) {
            if (summon.type() != ActionType.SUMMON) {
                continue;
            }
            GameState after = simulator.apply(start, summon);
            var score = evaluator.evaluate(after);
            if (score.outcome() >= 0 && (best == null || score.compareTo(best.score()) > 0)) {
                best = new TurnPlan(after, List.of(summon), score, PlanFamily.DEVELOPMENT);
            }
        }
        return best == null ? pass : best;
    }

    TurnPlan keepIdleChargesInHand(GameState start, TurnPlan plan) {
        int handSize = plan.end().ally().handSize();
        if (handSize >= 5) {
            return plan;
        }
        Set<Integer> kept = new HashSet<>();
        for (Action summon : plan.actions()) {
            if (summon.type() != ActionType.SUMMON) {
                continue;
            }
            var card = start.ally().card(summon.source()).definition();
            if (!freeCharge(card)) {
                continue;
            }
            int id = summon.source();
            if (plan.actions().stream().anyMatch(action -> action.type() == ActionType.ATTACK
                    && action.source() == id)) {
                continue;
            }
            kept.add(id);
            handSize++;
            for (Action action : plan.actions()) {
                if (action.type() == ActionType.USE && action.target() == id) {
                    handSize++;
                }
            }
            if (handSize >= 5) {
                break;
            }
        }
        if (kept.isEmpty()) {
            return plan;
        }
        List<Action> actions = new ArrayList<>();
        GameState end = start;
        for (Action action : plan.actions()) {
            if ((action.type() == ActionType.SUMMON && kept.contains(action.source()))
                    || (action.type() == ActionType.USE && kept.contains(action.target()))) {
                continue;
            }
            actions.add(action);
            end = simulator.apply(end, action);
            if (end.winner() >= 0) {
                break;
            }
        }
        return new TurnPlan(end, List.copyOf(actions), evaluator.evaluate(end), plan.family());
    }

    private boolean freeCharge(CardDefinition card) {
        return card.type() == CardType.CREATURE && card.cost() == 0 && card.attack() == 1 && card.defense() == 1
                && card.has(Ability.CHARGE) && card.selfHealth() == 0 && card.enemyHealth() == 0 && card.draw() == 0;
    }

    TurnPlan stripLargeWard(GameState start, TurnPlan plan) {
        GameState end = plan.end();
        if (end.winner() >= 0 || end.defender().board.stream().noneMatch(target -> target.attack() >= 5 && target.has(Ability.WARD))) {
            return plan;
        }
        CreatureState target = null;
        boolean guarded = end.defender().hasGuard();
        for (CreatureState enemy : end.defender().board) {
            if (enemy.attack() >= 5 && enemy.has(Ability.WARD) && !enemy.has(Ability.DRAIN)
                    && (!guarded || enemy.has(Ability.GUARD))
                    && (target == null || enemy.attack() > target.attack())) {
                target = enemy;
            }
        }
        if (target == null) {
            return plan;
        }
        List<Action> actions = new ArrayList<>(plan.actions());
        var spare = end.actor().hand.stream().filter(card -> freeCharge(card.definition())).findFirst();
        if (spare.isPresent() && end.actor().board.size() < PlayerState.BOARD_LIMIT) {
            int id = spare.get().id();
            Action summon = Action.summon(id);
            Action attack = Action.attack(id, target.id());
            actions.add(summon);
            actions.add(attack);
            end = simulator.apply(simulator.apply(end, summon), attack);
        } else {
            if (actions.isEmpty()) {
                return plan;
            }
            int index = actions.size() - 1;
            Action last = actions.get(index);
            if (last.type() != ActionType.ATTACK || last.target() != Action.HERO
                    || start.actor().hand.stream().noneMatch(card -> card.id() == last.source()
                            && freeCharge(card.definition()))) {
                return plan;
            }
            Action hit = Action.attack(last.source(), target.id());
            end = start;
            for (Action played : actions.subList(0, index)) {
                end = simulator.apply(end, played);
            }
            if (!legal.generate(end).contains(hit)) {
                return plan;
            }
            actions.set(index, hit);
            end = simulator.apply(end, hit);
        }
        return new TurnPlan(end, List.copyOf(actions), evaluator.evaluate(end), plan.family());
    }

    List<TurnPlan> freeChargeTrades(List<TurnPlan> plans, SearchBudget budget) {
        TurnPlan ward = null;
        TurnPlan removal = null;
        for (TurnPlan plan : plans) {
            GameState start = plan.end();
            if (start.winner() >= 0 || start.actor().board.size() >= PlayerState.BOARD_LIMIT || budget.expired()) {
                continue;
            }
            var charges = start.actor().hand.stream().filter(card -> freeCharge(card.definition())).limit(2).toList();
            if (charges.isEmpty()) {
                continue;
            }
            boolean guarded = start.defender().hasGuard();
            for (CreatureState target : start.defender().board) {
                boolean shielded = target.has(Ability.WARD);
                if ((guarded && !target.has(Ability.GUARD)) || (!shielded && target.defense() > charges.size())) {
                    continue;
                }
                GameState end = start;
                List<Action> actions = new ArrayList<>(plan.actions());
                for (var charge : charges) {
                    if (budget.expired() || end.actor().board.size() >= PlayerState.BOARD_LIMIT) {
                        break;
                    }
                    Action summon = Action.summon(charge.id());
                    Action attack = Action.attack(charge.id(), target.id());
                    actions.add(summon);
                    actions.add(attack);
                    end = simulator.apply(simulator.apply(end, summon), attack);
                    budget.visit();
                    budget.visit();
                    boolean killed = end.defender().board.stream().noneMatch(creature -> creature.id() == target.id());
                    if (killed || shielded) {
                        var score = evaluator.evaluate(end);
                        TurnPlan candidate = new TurnPlan(end, List.copyOf(actions), score, PlanFamily.REMOVAL);
                        if (killed && (removal == null || score.compareTo(removal.score()) > 0)) {
                            removal = candidate;
                        } else if (shielded && (ward == null || score.compareTo(ward.score()) > 0)) {
                            ward = candidate;
                        }
                        break;
                    }
                }
            }
        }
        List<TurnPlan> trades = new ArrayList<>(2);
        if (removal != null) {
            trades.add(removal);
        }
        if (ward != null) {
            trades.add(ward);
        }
        return trades;
    }

    public TurnPlan cheapKnockout(GameState start, SearchBudget budget) {
        int limit = budget.nodes() + 40;
        TurnPlan best = null;
        for (CreatureState target : start.defender().board) {
            if (target.has(Ability.WARD)) {
                continue;
            }
            for (CreatureState attacker : start.actor().board) {
                if (budget.expired() || budget.nodes() >= limit) {
                    return best;
                }
                if (!attacker.ready() || attacker.attack() <= 0 || attacker.attack() >= target.attack()
                        || (attacker.attack() < target.defense() && !attacker.has(Ability.LETHAL))) {
                    continue;
                }
                Action hit = Action.attack(attacker.id(), target.id());
                TurnPlan candidate = openCheapHit(start, hit, target.has(Ability.GUARD), new ArrayList<>(),
                        new HashSet<>(), budget, limit);
                if (candidate != null && (best == null || candidate.score().compareTo(best.score()) < 0)) {
                    best = candidate;
                }
            }
        }
        return best;
    }

    private TurnPlan openCheapHit(GameState state, Action hit, boolean targetGuards, List<Action> path,
                                 Set<PositionKey> seen, SearchBudget budget, int limit) {
        if (budget.expired() || budget.nodes() >= limit || state.winner() >= 0
                || !seen.add(PositionKey.of(state))) {
            return null;
        }
        if (!state.defender().hasGuard() || targetGuards) {
            budget.visit();
            List<Action> actions = new ArrayList<>(path);
            actions.add(hit);
            GameState end = simulator.apply(state, hit);
            return finishFreeAttacks(new TurnPlan(end, List.copyOf(actions), evaluator.evaluate(end), PlanFamily.REMOVAL));
        }
        TurnPlan best = null;
        for (Action attack : legal.generate(state)) {
            if (budget.expired() || budget.nodes() >= limit) {
                break;
            }
            if (attack.type() != ActionType.ATTACK || attack.source() == hit.source()
                    || state.actor().creature(attack.source()).attack() <= 0) {
                continue;
            }
            budget.visit();
            path.add(attack);
            TurnPlan candidate = openCheapHit(simulator.apply(state, attack), hit, false, path, seen, budget, limit);
            path.remove(path.size() - 1);
            if (candidate != null && (best == null || candidate.score().compareTo(best.score()) < 0)) {
                best = candidate;
            }
        }
        return best;
    }

    TurnPlan finishFreeAttacks(TurnPlan plan) {
        GameState end = plan.end();
        if (end.winner() >= 0 || end.defender().hasGuard()) {
            return plan;
        }
        List<Action> actions = null;
        for (CreatureState creature : plan.end().actor().board) {
            if (!creature.ready() || creature.attack() == 0) {
                continue;
            }
            if (actions == null) {
                actions = new ArrayList<>(plan.actions());
            }
            Action attack = Action.attack(creature.id(), Action.HERO);
            actions.add(attack);
            end = simulator.apply(end, attack);
            if (end.winner() >= 0) {
                break;
            }
        }
        return actions == null ? plan : new TurnPlan(end, List.copyOf(actions), evaluator.evaluate(end), plan.family());
    }

    TurnPlan splitDevelopment(GameState start, List<TurnPlan> finalists, SearchBudget budget) {
        Set<PositionKey> seen = new HashSet<>();
        Set<PositionKey> attackPositions = new HashSet<>();
        for (TurnPlan plan : finalists) {
            seen.add(PositionKey.of(plan.end()));
        }
        TurnPlan best = null;
        int bestBoard = Integer.MIN_VALUE;
        int bestRemovedAttack = -1;
        int limit = budget.nodes() + 64;
        for (TurnPlan plan : finalists) {
            if (budget.expired() || budget.nodes() >= limit) {
                break;
            }
            if (plan.end().enemy().board.size() >= start.enemy().board.size()) {
                continue;
            }
            GameState after = start;
            List<Action> attacks = new ArrayList<>();
            for (Action action : plan.actions()) {
                if (budget.expired() || budget.nodes() >= limit) {
                    return best;
                }
                if (action.type() == ActionType.ATTACK && legal.generate(after).contains(action)) {
                    after = simulator.apply(after, action);
                    attacks.add(action);
                    budget.visit();
                }
            }
            if (after.enemy().board.size() >= start.enemy().board.size()
                    || !attackPositions.add(PositionKey.of(after))) {
                continue;
            }
            GameState attacked = after;
            int removedAttack = start.enemy().board.stream()
                    .filter(c -> attacked.enemy().board.stream().noneMatch(left -> left.id() == c.id()))
                    .mapToInt(CreatureState::attack).max().orElse(0);
            var summons = legal.generate(after).stream().filter(action -> action.type() == ActionType.SUMMON
                    && !start.ally().card(action.source()).definition().has(Ability.LETHAL)).toList();
            for (int first = 0; first < summons.size(); first++) {
                Action summon = summons.get(first);
                GameState one = simulator.apply(after, summon);
                for (Action other : summons.subList(first + 1, summons.size())) {
                    if (budget.expired() || budget.nodes() >= limit) {
                        return best;
                    }
                    if (!legal.generate(one).contains(other)) {
                        continue;
                    }
                    budget.visit();
                    GameState end = simulator.apply(one, other);
                    if (!seen.add(PositionKey.of(end)) || end.winner() >= 0) {
                        continue;
                    }
                    var score = evaluator.evaluate(end);
                    int board = score.board();
                    if (end.enemy().board.stream().anyMatch(c -> c.attack() > 0 && c.has(Ability.LETHAL))) {
                        board -= 4 * end.ally().board.stream().filter(c ->
                                c.summoned() && c.has(Ability.GUARD) && !c.has(Ability.WARD))
                                .mapToInt(CreatureState::defense).max().orElse(0);
                    }
                    if (best == null || score.safety() > best.score().safety()
                            || (score.safety() == best.score().safety() && (removedAttack > bestRemovedAttack
                                || (removedAttack == bestRemovedAttack && board > bestBoard)))) {
                        List<Action> actions = new ArrayList<>(attacks);
                        actions.add(summon);
                        actions.add(other);
                        best = new TurnPlan(end, List.copyOf(actions), score, PlanFamily.DEVELOPMENT);
                        bestBoard = board;
                        bestRemovedAttack = removedAttack;
                    }
                }
            }
        }
        return best;
    }

    TurnPlan preserveDrain(GameState start, TurnPlan plan, SearchBudget budget) {
        List<Action> actions = plan.actions();
        for (int tradeIndex = 0; tradeIndex < actions.size() && !budget.expired(); tradeIndex++) {
            Action trade = actions.get(tradeIndex);
            CreatureState drain = findCreature(start, trade.source());
            if (trade.type() != ActionType.ATTACK || trade.target() == Action.HERO
                    || drain == null || drain.attack() < 2 || !drain.has(Ability.DRAIN)
                    || findCreature(plan.end(), drain.id()) != null) {
                continue;
            }
            for (int faceIndex = 0; faceIndex < actions.size() && !budget.expired(); faceIndex++) {
                Action face = actions.get(faceIndex);
                CreatureState survivor = findCreature(plan.end(), face.source());
                if (face.type() != ActionType.ATTACK || face.target() != Action.HERO || survivor == null
                        || survivor.attack() != drain.attack() || survivor.has(Ability.DRAIN)) {
                    continue;
                }
                List<Action> swapped = new ArrayList<>(actions);
                swapped.set(tradeIndex, Action.attack(face.source(), trade.target()));
                swapped.set(faceIndex, Action.attack(trade.source(), Action.HERO));
                GameState end = start;
                for (Action action : swapped) {
                    if (budget.expired() || !legal.generate(end).contains(action)) {
                        end = null;
                        break;
                    }
                    budget.visit();
                    end = simulator.apply(end, action);
                }
                if (end != null && end.actor().health >= plan.end().actor().health
                        && findCreature(end, drain.id()) != null
                        && findCreature(end, survivor.id()) == null
                        && end.defender().health == plan.end().defender().health
                        && end.defender().board.equals(plan.end().defender().board)) {
                    return new TurnPlan(end, List.copyOf(swapped), evaluator.evaluate(end), plan.family());
                }
            }
        }
        return null;
    }

    private CreatureState findCreature(GameState state, int id) {
        return state.actor().board.stream().filter(creature -> creature.id() == id).findFirst().orElse(null);
    }

    // Une attaque directe gratuite se teste sans poursuivre la recherche combinatoire. La règle des
    // gardes et les PV (y compris Drain) sont toujours appliqués par les mêmes services.
    private TurnPlan directWin(GameState state) {
        if (state.winner() >= 0 || state.defender().hasGuard()) {
            return null;
        }
        int damage = 0;
        for (var creature : state.actor().board) {
            if (creature.ready()) {
                damage += creature.attack();
            }
        }
        if (damage < state.defender().health) {
            return null;
        }
        List<Action> actions = new ArrayList<>();
        GameState result = state;
        for (var creature : state.actor().board) {
            if (creature.ready() && creature.attack() > 0) {
                Action action = Action.attack(creature.id(), Action.HERO);
                actions.add(action);
                result = simulator.apply(result, action);
                if (result.winner() == state.active()) {
                    return new TurnPlan(result, List.copyOf(actions), evaluator.evaluate(result), PlanFamily.LETHAL);
                }
            }
        }
        return null;
    }

    public List<TurnPlan> find(GameState start, int width, int maxPlans, SearchBudget budget, int allowance) {
        return find(start, width, maxPlans, budget, allowance, false);
    }

    public List<TurnPlan> find(GameState start, int width, int maxPlans, SearchBudget budget, int allowance,
                               boolean diversify) {
        return search(start, width, maxPlans, budget, allowance, diversify).plans();
    }

    Result search(GameState start, int width, int maxPlans, SearchBudget budget, int allowance, boolean diversify) {
        return search(start, width, maxPlans, budget, allowance, diversify, diversify ? 160 : 64);
    }

    Result search(GameState start, int width, int maxPlans, SearchBudget budget, int allowance,
                  boolean diversify, int lethalAllowance) {
        TurnPlan stop = pass(start);
        List<TurnPlan> best = new ArrayList<>();
        best.add(stop);
        TurnPlan direct = directWin(start);
        if (direct != null) {
            return new Result(List.of(direct), TacticalLethal.Status.FOUND, false);
        }
        TacticalLethal.Result lethal = tactical.find(start, budget, lethalAllowance);
        if (lethal.plan() != null) {
            return new Result(List.of(lethal.plan()), lethal.status(), false);
        }
        // Le tour réel conserve des plans de différents styles. Les ripostes simulées utilisent
        // un classement plus étroit pour laisser du temps aux autres branches.
        CandidatePool.Initial initial = diversify ? new CandidatePool.Initial(start, stop.score().safety()) : null;
        CandidatePool pool = initial == null ? null : new CandidatePool(initial, 5);
        if (pool != null) {
            pool.offer(stop);
        }
        int rankedLimit = diversify ? maxPlans * 3 : maxPlans;
        List<TurnPlan> frontier = List.of(stop);
        Set<PositionKey> visited = new HashSet<>();
        visited.add(PositionKey.of(start));
        int endOfAllowance = budget.nodes() + allowance;

        // Arrêter son tour est possible après chaque action. On garde donc les bons résultats
        // dans best, même si leur séquence est plus courte que celle du dernier niveau exploré.
        while (!frontier.isEmpty()) {
            List<TurnPlan> next = new ArrayList<>();
            CandidatePool prefixes = initial == null ? null : new CandidatePool(initial, 1);
            TurnPlan tradePrefix = null;
            for (TurnPlan candidate : frontier) {
                for (Action action : legal.generate(candidate.end())) {
                    if (budget.expired() || budget.nodes() >= endOfAllowance) {
                        budget.recordTruncatedTurn(endOfAllowance);
                        return new Result(pool == null ? best : pool.select(best, maxPlans), lethal.status(), true);
                    }
                    // Une attaque à zéro ne change ni le défenseur, ni le héros. L'unique exception
                    // utile est de sacrifier l'attaquant contre une créature pour libérer une place.
                    if (action.type() == ActionType.ATTACK
                            && candidate.end().actor().creature(action.source()).attack() == 0
                            && (action.target() == Action.HERO
                                || candidate.end().defender().creature(action.target()).attack() == 0)) {
                        continue;
                    }
                    budget.visit();
                    GameState after = simulator.apply(candidate.end(), action);
                    // Plusieurs ordres d'actions peuvent produire le même état. On ne l'explore qu'une fois.
                    if (!visited.add(PositionKey.of(after))) {
                        continue;
                    }
                    var score = evaluator.evaluate(after);
                    if (pool == null && !fits(best, score, start.active(), rankedLimit)
                            && !fits(next, score, start.active(), width)) {
                        continue;
                    }
                    List<Action> path = new ArrayList<>(candidate.actions());
                    path.add(action);
                    TurnPlan plan = new TurnPlan(after, List.copyOf(path), score);
                    if (after.winner() == start.active()) {
                        // Fin de partie vérifiée ce tour avec les cartes et actions du scénario.
                        return new Result(List.of(new TurnPlan(after, plan.actions(), score, PlanFamily.LETHAL)),
                                TacticalLethal.Status.FOUND, false);
                    }
                    if (pool != null) {
                        pool.offer(plan);
                    }
                    insert(best, plan, start.active(), rankedLimit);
                    if (after.winner() < 0) {
                        if (prefixes != null) {
                            prefixes.offer(plan);
                            if ((tradePrefix == null || score.compareTo(tradePrefix.score()) > 0)
                                    && canFinishTrade(candidate.end(), plan.end(), action)) {
                                tradePrefix = plan;
                            }
                        }
                        insert(next, plan, start.active(), width);
                    }
                }
            }
            frontier = prefixes == null ? next : prefixes.extend(next, width, tradePrefix);
        }
        return new Result(pool == null ? best : pool.select(best, maxPlans), lethal.status(), false);
    }

    // Le premier sacrifice coûte du plateau avant que le second retire la cible.
    private boolean canFinishTrade(GameState before, GameState after, Action action) {
        if (action.type() != ActionType.ATTACK || action.target() == Action.HERO) {
            return false;
        }
        CreatureState target = before.defender().creature(action.target());
        CreatureState first = before.actor().creature(action.source());
        if (first.abilities() != 0 || first.attack() <= 0 || first.defense() > target.attack()
                || first.attack() >= target.defense() || target.has(Ability.WARD)
                || (after.defender().hasGuard() && !target.has(Ability.GUARD))) {
            return false;
        }
        for (CreatureState second : after.actor().board) {
            if (!second.ready() || second.abilities() != 0 || second.defense() > target.attack()
                    || second.attack() != target.defense() - first.attack()) {
                continue;
            }
            for (CreatureState survivor : after.actor().board) {
                if (survivor.abilities() == 0 && survivor.attack() == target.defense()
                        && survivor.defense() <= target.attack()
                        && survivor.defense() > first.defense() + second.defense()) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean fits(List<TurnPlan> plans, CombatScore score, int active, int limit) {
        return plans.size() < limit || compare(score.compareTo(plans.get(plans.size() - 1).score()), active) > 0;
    }

    private void insert(List<TurnPlan> plans, TurnPlan candidate, int active, int limit) {
        int position = 0;
        while (position < plans.size()
                && compare(candidate.score().compareTo(plans.get(position).score()), active) <= 0) {
            position++;
        }
        if (position < limit) {
            plans.add(position, candidate);
            if (plans.size() > limit) {
                plans.remove(limit);
            }
        }
    }

    // Le score est toujours exprimé du point de vue du bot. L'adversaire préfère le minimiser.
    private int compare(int order, int active) {
        return active == 0 ? order : -order;
    }
}
