package locm.combat.search;

import java.util.List;
import locm.model.CardInstance;
import locm.model.CreatureState;
import locm.model.PlayerState;

/**
 * Clé d'égalité d'une branche pendant un seul tour. Le lanceur ne change jamais un état une fois
 * qu'il l'a transmis à la recherche, donc la clé peut réutiliser les deux listes de cet état.
 */
record PlayerSnapshot(int health, int mana, int deck, int rune, int nextDraw, int runeDraw, int hiddenHand,
                      List<CardInstance> hand, List<CreatureState> board) {
    static PlayerSnapshot of(PlayerState player) {
        return new PlayerSnapshot(player.health, player.mana, player.deck, player.rune,
                player.nextDraw, player.runeDraw, player.hiddenHand, player.hand, player.board);
    }
}
