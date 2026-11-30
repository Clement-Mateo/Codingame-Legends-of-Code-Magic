package locm.combat.rules;

import locm.model.PlayerState;

/** Les runes sont consommées au moment du changement de PV, jamais une deuxième fois après un soin. */
public final class HealthRules {
    private static final int FATIGUE_TURN = 50;

    public void change(PlayerState player, int delta) {
        player.health += delta;
        while (delta < 0 && player.rune > 0 && player.health <= player.rune) {
            player.rune -= 5;
            player.nextDraw++;
            player.runeDraw++;
        }
    }

    /** Une tentative de pioche à vide fixe les PV au seuil de rune et abaisse le seuil suivant. */
    public void fatigue(PlayerState player) {
        player.health = player.rune;
        player.rune = Math.max(0, player.rune - 5);
    }

    public boolean deckExhausted(PlayerState player, int ply) {
        return player.deck == 0 || ply / 2 >= FATIGUE_TURN;
    }

    /** Calcule les PV après la pioche sans remplir la main ni modifier l'état de recherche. */
    public int healthAfterDraw(PlayerState player, int ply) {
        int cardsInDeck = deckExhausted(player, ply) ? 0 : player.deck;
        int freeSlots = PlayerState.HAND_LIMIT - player.handSize();

        // L'arbitre vérifie le deck avant la place en main. Si la dernière carte rentre
        // exactement, la tentative suivante déclenche quand même la fatigue.
        if (cardsInDeck > freeSlots || player.nextDraw <= cardsInDeck) {
            return player.health;
        }
        int missedDraws = player.nextDraw - cardsInDeck;
        return Math.max(0, player.rune - (missedDraws - 1) * 5);
    }
}
