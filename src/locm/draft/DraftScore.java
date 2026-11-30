package locm.draft;

/** Détail affichable du score : les bonus de construction du deck restent visibles séparément. */
public record DraftScore(double base, double abilities, double curve, double balance, double flexibility) {
    public double total() {
        return base + abilities + curve + balance + flexibility;
    }
}
