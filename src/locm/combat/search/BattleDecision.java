package locm.combat.search;

import java.util.List;

/** La profondeur est exprimée en demi-tours et inclut le tour réellement joué. */
public record BattleDecision(PlanAssessment chosen, List<PlanAssessment> comparisons, int depth,
                             int nodes, SearchBudget.Truncations truncations, long elapsedMillis, String cutoff, String hiddenComparison) {
    public int truncatedTurns() {
        return truncations.total();
    }
}
