package locm.combat.evaluation;

/**
 * Valeur du point de vue du bot, quel que soit le joueur actif. L'ordre des champs est la politique
 * de décision : une amélioration du plateau ne peut pas compenser une défaite dans la simulation.
 */
public record CombatScore(int outcome, int endPriority, int safety, int board, int pressure)
        implements Comparable<CombatScore> {
    @Override
    public int compareTo(CombatScore other) {
        int order = Integer.compare(outcome, other.outcome);
        if (order != 0) {
            return order;
        }
        // Gagner tôt évite de laisser une réponse. À défaut de survie, retarder la défaite laisse une chance.
        if (outcome != 0) {
            return Integer.compare(endPriority, other.endPriority);
        }
        order = Integer.compare(safety, other.safety);
        if (order != 0) {
            return order;
        }
        order = Integer.compare(board, other.board);
        return order != 0 ? order : Integer.compare(pressure, other.pressure);
    }
}
