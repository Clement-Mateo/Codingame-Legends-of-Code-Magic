package locm.combat.search;

/** Une échéance réelle protège le chrono. Le plafond d'états limite aussi les allocations par tour. */
public final class SearchBudget {
    private final long start;
    private final long deadline;
    private long phaseDeadline = Long.MAX_VALUE;
    private int nodes;
    private int truncatedTurns;
    private String cutoff;

    public SearchBudget(long start, int milliseconds) {
        this.start = start;
        deadline = start + milliseconds * 1_000_000L;
    }

    public boolean expired() {
        long now = System.nanoTime();
        if (cutoff == null) {
            if (nodes >= 9_000) {
                cutoff = "plafond d'états";
            } else if (now >= deadline) {
                cutoff = "chrono";
            }
        }
        return cutoff != null || now >= phaseDeadline;
    }

    long splitPhase(int remainingShares) {
        long previous = phaseDeadline;
        long now = System.nanoTime();
        phaseDeadline = now + Math.max(0, Math.min(deadline, previous) - now) / remainingShares;
        return previous;
    }

    void restorePhase(long previous) {
        phaseDeadline = previous;
    }

    public String cutoff() {
        return expired() ? cutoff : "";
    }

    public void visit() {
        nodes++;
    }

    public int nodes() {
        return nodes;
    }

    // Ce compteur distingue une recherche terminée dans le temps d'une recherche exhaustive.
    // Un tour peut atteindre son plafond individuel même si l'arbre descend jusqu'à quatre niveaux.
    public void recordTruncatedTurn() {
        truncatedTurns++;
    }

    public int truncatedTurns() {
        return truncatedTurns;
    }

    public long elapsedMillis() {
        return (System.nanoTime() - start) / 1_000_000L;
    }
}
