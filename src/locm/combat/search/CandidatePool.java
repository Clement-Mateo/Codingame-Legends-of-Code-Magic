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
    private final Initial initial;
    private final int alternativesPerFamily;
    private static final ThreatEvaluator THREATS = new ThreatEvaluator();
    private final EnumMap<PlanFamily, List<FamilyPlan>> families = new EnumMap<>(PlanFamily.class);

    private record FamilyPlan(int value, TurnPlan plan) {}
    record Initial(GameState state, int threat, int guard, int development, int safety, boolean hasItem) {
        Initial(GameState state, int safety) {
            this(state, THREATS.boardThreat(state.enemy(), state.ally()),
                    protection(state.ally(), state.enemy()), CandidatePool.development(state.ally()), safety,
                    state.ally().hand.stream().anyMatch(card -> card.definition().type() != CardType.CREATURE));
        }
    }

    CandidatePool(Initial initial, int alternativesPerFamily) {
        this.initial = initial;
        this.alternativesPerFamily = alternativesPerFamily;
    }

    void offer(TurnPlan plan) {
        if (plan.end().winner() == 1) {
            return;
        }
        PlayerState ally = plan.end().ally();
        PlayerState enemy = plan.end().enemy();
        GameState start = initial.state();
        int summoned = 0;
        boolean spentItem = false;
        for (var action : plan.actions()) {
            summoned += action.type() == ActionType.SUMMON ? 1 : 0;
            spentItem |= action.type() == ActionType.USE;
        }
        // Comparer la menace contre le même plateau pour isoler l'effet des retraits.
        keep(PlanFamily.REMOVAL, initial.threat() - THREATS.boardThreat(enemy, start.ally()), plan);
        int safetyGain = plan.score().safety() - initial.safety();
        int guardGain = protection(ally, start.enemy()) - initial.guard();
        keep(PlanFamily.PROTECTION, 64 * safetyGain + guardGain, plan);
        if (summoned > 0) {
            keep(PlanFamily.DEVELOPMENT, 4096 * summoned + development(ally) - initial.development(), plan);
        }
        keep(PlanFamily.PRESSURE, start.enemy().health - enemy.health, plan);
        if (initial.hasItem()) {
            keep(spentItem ? PlanFamily.ITEMS : PlanFamily.CONSERVATION, 1, plan);
        }
    }

    private static int protection(PlayerState side, PlayerState opponent) {
        int value = 0;
        for (var creature : side.board) {
            if (creature.has(Ability.GUARD)) {
                value += THREATS.guardValue(creature, side, opponent);
            }
        }
        return value;
    }

    private static int development(PlayerState side) {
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
        List<FamilyPlan> group = families.computeIfAbsent(family, ignored -> new ArrayList<>(alternativesPerFamily));
        int index = 0;
        for (; index < group.size(); index++) {
            FamilyPlan existing = group.get(index);
            if (value > existing.value() || (value == existing.value()
                    && plan.score().compareTo(existing.plan().score()) > 0)) {
                break;
            }
        }
        if (index < alternativesPerFamily) {
            group.add(index, new FamilyPlan(value, plan));
            if (group.size() > alternativesPerFamily) {
                group.remove(group.size() - 1);
            }
        }
    }

    List<TurnPlan> select(List<TurnPlan> ranked, int limit) {
        List<TurnPlan> result = new ArrayList<>();
        var seen = new HashSet<TacticalPosition>();
        for (var entry : families.entrySet()) {
            for (FamilyPlan candidate : entry.getValue()) {
                if (add(result, seen, candidate.plan(), entry.getKey(), limit)) {
                    break;
                }
            }
        }
        for (TurnPlan plan : ranked) {
            add(result, seen, plan, PlanFamily.GENERAL, limit);
        }
        result.sort((first, second) -> second.score().compareTo(first.score()));
        return result;
    }

    List<TurnPlan> extend(List<TurnPlan> ranked, int width, TurnPlan tradePrefix) {
        // Les plans de retrait et de protection peuvent commencer par une action dont
        // le score isolé est faible. Réserver leurs meilleurs préfixes garde ces lignes ouvertes.
        // Garder les deux options dans le faisceau leur permet encore d'être prolongées par une attaque
        // ou une invocation, dans la limite du nombre de préfixes autorisés.
        TurnPlan withItem = leader(PlanFamily.ITEMS);
        TurnPlan withoutItem = leader(PlanFamily.CONSERVATION);
        boolean compareItems = width >= 5 && withItem != null && withoutItem != null;
        int reserved = (compareItems ? 4 : 2) + (tradePrefix == null ? 0 : 1);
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
            TurnPlan leader = leader(family);
            if (leader != null && result.size() < width && !result.contains(leader)) {
                result.add(leader);
            }
        }
        if (tradePrefix != null && result.size() < width && !result.contains(tradePrefix)) {
            result.add(tradePrefix);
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

    private TurnPlan leader(PlanFamily family) {
        List<FamilyPlan> group = families.get(family);
        return group == null ? null : group.get(0).plan();
    }

    private boolean add(List<TurnPlan> result, HashSet<TacticalPosition> seen, TurnPlan plan, PlanFamily family, int limit) {
        if (result.size() < limit && seen.add(TacticalPosition.of(plan.end()))) {
            result.add(new TurnPlan(plan.end(), plan.actions(), plan.score(), family));
            return true;
        }
        return false;
    }
}
