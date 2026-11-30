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
import locm.model.GameState;

/** Explore l'ordre des actions par recherche en faisceau : à chaque étape on garde les meilleures positions. */
public final class TurnSearch {
    private final LegalActionGenerator legal = new LegalActionGenerator();
    private final ActionSimulator simulator = new ActionSimulator();
    private final PositionEvaluator evaluator = new PositionEvaluator();
    private final TacticalLethal tactical = new TacticalLethal();

    public TurnPlan pass(GameState state) {
        return new TurnPlan(state, List.of(), evaluator.evaluate(state));
    }

    // Une attaque directe gratuite se teste sans poursuivre la recherche combinatoire. La règle des
    // gardes et les PV (y compris Drain) sont toujours appliqués par les mêmes services.
    public TurnPlan directWin(GameState state) {
        if (state.winner() >= 0 || legal.hasGuard(state.defender())) {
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
        TurnPlan stop = pass(start);
        List<TurnPlan> best = new ArrayList<>();
        best.add(stop);
        TurnPlan direct = directWin(start);
        if (direct != null) {
            return List.of(direct);
        }
        TurnPlan lethal = tactical.find(start, budget, diversify ? 240 : 80);
        if (lethal != null) {
            return List.of(lethal);
        }
        // Le tour réel conserve des plans de différents styles. Les ripostes simulées utilisent
        // un classement plus étroit pour laisser du temps aux autres branches.
        CandidatePool pool = diversify ? new CandidatePool(start) : null;
        int rankedLimit = diversify ? maxPlans * 3 : maxPlans;
        List<TurnPlan> frontier = List.of(stop);
        Set<PositionKey> visited = new HashSet<>();
        visited.add(PositionKey.of(start));
        int endOfAllowance = budget.nodes() + allowance;

        // Arrêter son tour est possible après chaque action. On garde donc les bons résultats
        // dans best, même si leur séquence est plus courte que celle du dernier niveau exploré.
        while (!frontier.isEmpty()) {
            List<TurnPlan> next = new ArrayList<>();
            CandidatePool prefixes = diversify ? new CandidatePool(start) : null;
            for (TurnPlan candidate : frontier) {
                for (Action action : legal.generate(candidate.end())) {
                    if (budget.expired() || budget.nodes() >= endOfAllowance) {
                        budget.recordTruncatedTurn();
                        return pool == null ? best : pool.select(best, maxPlans);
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
                        return List.of(new TurnPlan(after, plan.actions(), score, PlanFamily.LETHAL));
                    }
                    if (pool != null) {
                        pool.offer(plan);
                    }
                    insert(best, plan, start.active(), rankedLimit);
                    if (after.winner() < 0) {
                        if (prefixes != null) {
                            prefixes.offer(plan);
                        }
                        insert(next, plan, start.active(), width);
                    }
                }
            }
            frontier = prefixes == null ? next : prefixes.extend(next, width);
        }
        return pool == null ? best : pool.select(best, maxPlans);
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
