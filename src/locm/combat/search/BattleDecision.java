package locm.combat.search;

import java.util.List;

/** La profondeur est exprimée en demi-tours et inclut le tour réellement joué. */
public record BattleDecision(PlanAssessment chosen, List<PlanAssessment> comparisons, int depth,
                             int nodes, int truncatedTurns, long elapsedMillis, String cutoff) {
}
