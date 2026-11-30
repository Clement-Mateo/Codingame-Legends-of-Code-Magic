package locm.combat.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.combat.evaluation.PositionEvaluator;
import locm.combat.rules.ActionSimulator;
import locm.combat.rules.LegalActionGenerator;
import locm.model.Ability;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;

/** Cherche un KO pendant ce tour avec un budget distinct de l'évaluation des plateaux. */
final class TacticalLethal {
    enum Status { FOUND, IMPOSSIBLE, INCONCLUSIVE }

    record Result(Status status, TurnPlan plan) {}
    private final LegalActionGenerator legal = new LegalActionGenerator();
    private final ActionSimulator simulator = new ActionSimulator();
    private final PositionEvaluator evaluator = new PositionEvaluator();

    Result find(GameState start, SearchBudget budget, int allowance) {
        if (start.winner() >= 0 || upperDamage(start) < start.defender().health) {
            return new Result(Status.IMPOSSIBLE, null);
        }
        int limit = budget.nodes() + allowance;
        TurnPlan plan = explore(start, new ArrayList<>(), new HashSet<>(), budget, limit);
        if (plan != null) {
            return new Result(Status.FOUND, plan);
        }
        Status status = budget.expired() || budget.nodes() >= limit ? Status.INCONCLUSIVE : Status.IMPOSSIBLE;
        return new Result(status, null);
    }

    private TurnPlan explore(GameState state, List<Action> path, Set<PositionKey> seen,
                             SearchBudget budget, int limit) {
        if (state.winner() == state.active()) {
            return new TurnPlan(state, List.copyOf(path), evaluator.evaluate(state), PlanFamily.LETHAL);
        }
        if (budget.expired() || budget.nodes() >= limit || state.winner() >= 0
                || upperDamage(state) < state.defender().health || !seen.add(PositionKey.of(state))) {
            return null;
        }

        // On examine d'abord les buffs d'attaque et l'ouverture des gardes. Le simulateur
        // résout les deux impacts et tient compte de la défense restante pour chaque Percée.
        List<Action> actions = legal.generate(state);
        actions.sort(Comparator.comparingInt((Action action) -> priority(state, action)).reversed());
        for (Action action : actions) {
            if (budget.expired() || budget.nodes() >= limit) {
                break;
            }
            budget.visit();
            path.add(action);
            TurnPlan win = explore(simulator.apply(state, action), path, seen, budget, limit);
            path.remove(path.size() - 1);
            if (win != null) {
                return win;
            }
        }
        return null;
    }

    private int upperDamage(GameState state) {
        int damage = 0;
        boolean grantCharge = false;
        for (var instance : state.actor().hand) {
            var card = instance.definition();
            if (card.cost() <= state.actor().mana && card.type() == CardType.GREEN && card.has(Ability.CHARGE)) {
                grantCharge = true;
            }
        }
        // Cette borne ignore les gardes, le cumul des coûts et la capacité du plateau.
        // Elle écarte les branches impossibles sans prétendre prouver qu'un létal existe.
        for (CreatureState creature : state.actor().board) {
            if (creature.ready() || (grantCharge && !creature.attacked())) {
                damage += creature.attack();
            }
        }
        for (var instance : state.actor().hand) {
            var card = instance.definition();
            if (card.cost() > state.actor().mana) {
                continue;
            }
            damage += Math.max(0, -card.enemyHealth());
            if (card.type() == CardType.BLUE) {
                damage += Math.max(0, -card.defense());
            } else if (card.type() == CardType.GREEN
                    || (card.type() == CardType.CREATURE && (card.has(Ability.CHARGE) || grantCharge))) {
                damage += Math.max(0, card.attack());
            }
        }
        return damage;
    }

    private int priority(GameState state, Action action) {
        if (action.type() == ActionType.ATTACK) {
            CreatureState attacker = state.actor().creature(action.source());
            if (action.target() == Action.HERO) {
                return 30 + attacker.attack();
            }
            CreatureState target = state.defender().creature(action.target());
            if (target.has(Ability.GUARD) && target.has(Ability.WARD) && attacker.attack() > 0) {
                return 48 - Math.min(16, attacker.attack()) - (attacker.has(Ability.LETHAL) ? 8 : 0);
            }
            if (target.has(Ability.GUARD) && attacker.has(Ability.LETHAL) && attacker.attack() > 0) {
                return 48 + (attacker.has(Ability.BREAKTHROUGH) ? attacker.attack() : -Math.min(4, attacker.attack() - 1));
            }
            return (target.has(Ability.GUARD) ? 25 : 0)
                    + (attacker.has(Ability.LETHAL) ? 4 : 0) + attacker.attack();
        }
        var card = state.actor().card(action.source()).definition();
        return switch (card.type()) {
            case GREEN -> buffPriority(state.actor().creature(action.target()), card.attack(),
                    card.has(Ability.CHARGE));
            case BLUE, RED -> (action.target() == Action.HERO ? 44
                    : state.defender().creature(action.target()).has(Ability.GUARD) ? 42 : 12) - card.defense();
            case CREATURE -> card.has(Ability.CHARGE) ? 28 + card.attack() : 5 - card.enemyHealth();
        };
    }

    private int buffPriority(CreatureState target, int attackBonus, boolean charge) {
        // Sur une cible avec Percée, un point supplémentaire peut traverser un garde déjà affaibli.
        return (target.ready() ? 38 : 15) + attackBonus + (charge ? 12 : 0)
                + (attackBonus > 0 && target.has(Ability.BREAKTHROUGH) ? 8 : 0);
    }
}
