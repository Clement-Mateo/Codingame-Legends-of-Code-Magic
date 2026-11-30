package locm.combat.search;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import locm.combat.action.ActionType;
import locm.combat.evaluation.ThreatEvaluator;
import locm.model.Ability;
import locm.model.CardType;
import locm.model.GameState;
import locm.model.PlayerState;

/** Conserve des finalistes de retrait, de protection, de développement et de pression. */
final class CandidatePool {
    private final GameState start;
    private final ThreatEvaluator threats = new ThreatEvaluator();
    private final EnumMap<PlanFamily, TurnPlan> leaders = new EnumMap<>(PlanFamily.class);
    private final EnumMap<PlanFamily, Integer> values = new EnumMap<>(PlanFamily.class);
    private final int initialThreat;
    private final int initialGuard;
    private final int initialDevelopment;
    // Identifiants des objets rouges et bleus disponibles au départ de la recherche du tour.
    private final HashSet<Integer> hostileItems = new HashSet<>();
    private TurnPlan withItem;
    private TurnPlan withoutItem;

    CandidatePool(GameState start) {
        this.start = start;
        initialThreat = threats.boardThreat(start.enemy(), start.ally());
        initialGuard = protection(start.ally(), start.enemy());
        initialDevelopment = development(start.ally());
        for (var card : start.ally().hand) {
            CardType type = card.definition().type();
            if (type == CardType.RED || type == CardType.BLUE) {
                hostileItems.add(card.id());
            }
        }
    }

    void offer(TurnPlan plan) {
        if (plan.end().winner() == 1) {
            return;
        }
        PlayerState ally = plan.end().ally();
        PlayerState enemy = plan.end().enemy();
        // Comparer la menace contre le même plateau pour isoler l'effet des retraits.
        keep(PlanFamily.REMOVAL, initialThreat - threats.boardThreat(enemy, start.ally()), plan);
        keep(PlanFamily.PROTECTION, protection(ally, start.enemy()) - initialGuard, plan);
        keep(PlanFamily.DEVELOPMENT, development(ally) - initialDevelopment, plan);
        keep(PlanFamily.PRESSURE, start.enemy().health - enemy.health, plan);
        if (!hostileItems.isEmpty()) {
            // Comparer le meilleur plan qui dépense au moins un de ces objets à celui qui les garde tous.
            boolean spent = false;
            for (var action : plan.actions()) {
                spent |= action.type() == ActionType.USE && hostileItems.contains(action.source());
            }
            if (spent && better(plan, withItem)) {
                withItem = plan;
            }
            if (!spent && better(plan, withoutItem)) {
                withoutItem = plan;
            }
        }
    }

    private boolean better(TurnPlan plan, TurnPlan previous) {
        return previous == null || plan.score().compareTo(previous.score()) > 0;
    }

    private int protection(PlayerState side, PlayerState opponent) {
        int value = 0;
        for (var creature : side.board) {
            if (creature.has(Ability.GUARD)) {
                value += threats.guardValue(creature, side, opponent);
            }
        }
        return value;
    }

    private int development(PlayerState side) {
        int value = 0;
        for (var creature : side.board) {
            value += 2 * creature.attack() + creature.defense();
        }
        return value;
    }

    private void keep(PlanFamily family, int value, TurnPlan plan) {
        if (value <= 0) {
            return;
        }
        int previous = values.getOrDefault(family, 0);
        if (value > previous || (value == previous && plan.score().compareTo(leaders.get(family).score()) > 0)) {
            values.put(family, value);
            leaders.put(family, plan);
        }
    }

    List<TurnPlan> select(List<TurnPlan> ranked, int limit) {
        List<TurnPlan> result = new ArrayList<>();
        var seen = new HashSet<String>();
        add(result, seen, ranked.get(0), PlanFamily.GENERAL, limit);
        // On réserve des places aux deux choix sur les objets lorsque chacun a une ligne candidate.
        if (limit >= 3 && withItem != null && withoutItem != null) {
            add(result, seen, withoutItem, PlanFamily.GENERAL, limit);
            add(result, seen, withItem, PlanFamily.GENERAL, limit);
        }
        for (var entry : leaders.entrySet()) {
            add(result, seen, entry.getValue(), entry.getKey(), limit);
        }
        for (TurnPlan plan : ranked) {
            add(result, seen, plan, PlanFamily.GENERAL, limit);
        }
        return result;
    }

    List<TurnPlan> extend(List<TurnPlan> ranked, int width) {
        // Les plans de retrait et de protection peuvent commencer par une action dont
        // le score isolé est faible. Réserver leurs meilleurs préfixes garde ces lignes ouvertes.
        // Garder les deux options dans le faisceau leur permet encore d'être prolongées par une attaque
        // ou une invocation, dans la limite du nombre de préfixes autorisés.
        boolean compareItems = width >= 5 && withItem != null && withoutItem != null;
        int reserved = compareItems ? 4 : 2;
        List<TurnPlan> result = new ArrayList<>(ranked.subList(0, Math.min(ranked.size(), Math.max(0, width - reserved))));
        if (compareItems) {
            if (!result.contains(withoutItem)) {
                result.add(withoutItem);
            }
            if (!result.contains(withItem)) {
                result.add(withItem);
            }
        }
        for (PlanFamily family : List.of(PlanFamily.REMOVAL, PlanFamily.PROTECTION)) {
            TurnPlan leader = leaders.get(family);
            if (leader != null && result.size() < width && !result.contains(leader)) {
                result.add(leader);
            }
        }
        for (TurnPlan plan : ranked) {
            if (result.size() == width) {
                break;
            }
            if (!result.contains(plan)) {
                result.add(plan);
            }
        }
        return result;
    }

    private void add(List<TurnPlan> result, HashSet<String> seen, TurnPlan plan, PlanFamily family, int limit) {
        if (result.size() < limit && seen.add(TacticalPosition.of(plan.end()))) {
            result.add(new TurnPlan(plan.end(), plan.actions(), plan.score(), family));
        }
    }
}
