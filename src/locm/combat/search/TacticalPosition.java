package locm.combat.search;

import java.util.Arrays;
import locm.model.GameState;
import locm.model.PlayerState;

/** Clé des finalistes. Les copies interchangeables ne prennent qu'une place. */
final class TacticalPosition {
    static String of(GameState state) {
        return side(state.ally()) + "/" + side(state.enemy());
    }

    private static String side(PlayerState side) {
        // Cette clé sert après la décision de passer. L'adversaire voit les stats et les
        // capacités, puis les attaques se réinitialisent à notre retour. Une permutation
        // des états « a déjà attaqué » ne change donc plus le résultat de la séquence.
        String[] creatures = new String[side.board.size()];
        for (int i = 0; i < creatures.length; i++) {
            var creature = side.board.get(i);
            creatures[i] = creature.attack() + "/" + creature.defense() + "/" + creature.abilities()
                    + "/" + creature.cost() + "/" + creature.printedDefense();
        }
        int[] cards = new int[side.hand.size()];
        for (int i = 0; i < cards.length; i++) {
            cards[i] = side.hand.get(i).definition().number();
        }
        Arrays.sort(creatures);
        Arrays.sort(cards);
        return side.health + ":" + side.mana + ":" + side.rune + ":" + side.nextDraw
                + ":" + side.runeDraw + ":" + Arrays.toString(creatures) + ":" + Arrays.toString(cards);
    }
}
