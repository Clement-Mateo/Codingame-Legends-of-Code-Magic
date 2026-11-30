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

    public record DrawResult(int cardsDrawn, int health, int nextRune) {}

    public DrawResult resolveDraw(PlayerState player, int ply) {
        int cardsInDeck = ply / 2 >= FATIGUE_TURN ? 0 : player.deck;
        int freeSlots = PlayerState.HAND_LIMIT - player.handSize();
        int drawn = Math.min(player.nextDraw, Math.min(cardsInDeck, freeSlots));
        // L'arbitre vérifie le deck avant la place en main. Si la dernière carte rentre
        // exactement, la tentative suivante déclenche quand même la fatigue.
        if (cardsInDeck > freeSlots || player.nextDraw <= cardsInDeck) {
            return new DrawResult(drawn, player.health, player.rune);
        }
        int missedDraws = player.nextDraw - cardsInDeck;
        return new DrawResult(drawn, Math.max(0, player.rune - (missedDraws - 1) * 5),
                Math.max(0, player.rune - missedDraws * 5));
    }

    public int healthAfterDraw(PlayerState player, int ply) {
        return resolveDraw(player, ply).health();
    }
}
