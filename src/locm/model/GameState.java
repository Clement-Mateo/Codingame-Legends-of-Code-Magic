package locm.model;

/** Le siège 0 représente toujours notre bot. Le compteur de demi-tours débute à zéro en bataille. */
public record GameState(PlayerState ally, PlayerState enemy, int active, int ply) {
    public PlayerState actor() {
        return active == 0 ? ally : enemy;
    }

    public PlayerState defender() {
        return active == 0 ? enemy : ally;
    }

    public GameState copy() {
        return new GameState(ally.copy(), enemy.copy(), active, ply);
    }

    public int winner() {
        // L'arbitre donne la priorité au KO adverse si les deux héros tombent sur la même action.
        if (defender().health <= 0) {
            return active;
        }
        if (actor().health <= 0) {
            return 1 - active;
        }
        return -1;
    }
}
