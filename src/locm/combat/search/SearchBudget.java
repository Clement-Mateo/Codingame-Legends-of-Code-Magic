package locm.combat.search;

/** Une échéance réelle protège le chrono. Le plafond d'états limite aussi les allocations par tour. */
public final class SearchBudget {
    private final long start;
    private final long deadline;
    private long phaseDeadline = Long.MAX_VALUE;
    private int nodes;
    public record Truncations(int localQuota, int phaseDeadline, int globalTime, int globalQuota) {
        public int total() {
            return localQuota + phaseDeadline + globalTime + globalQuota;
        }
    }

    private int localTruncations;
    private int phaseTruncations;
    private int timeTruncations;
    private int globalQuotaTruncations;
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
        expired();
        return cutoff == null ? "" : cutoff;
    }

    public void visit() {
        nodes++;
    }

    public int nodes() {
        return nodes;
    }

    void recordTruncatedTurn(int localLimit) {
        long now = System.nanoTime();
        if (now >= deadline) {
            timeTruncations++;
        } else if (nodes >= 9_000) {
            globalQuotaTruncations++;
        } else if (now >= phaseDeadline) {
            phaseTruncations++;
        } else if (nodes >= localLimit) {
            localTruncations++;
        }
    }

    public Truncations truncations() {
        return new Truncations(localTruncations, phaseTruncations, timeTruncations, globalQuotaTruncations);
    }

    public int truncatedTurns() {
        return truncations().total();
    }

    public long elapsedMillis() {
        return (System.nanoTime() - start) / 1_000_000L;
    }
}
