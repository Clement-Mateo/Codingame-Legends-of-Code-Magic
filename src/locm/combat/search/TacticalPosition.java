package locm.combat.search;

import java.util.Arrays;
import locm.model.GameState;
import locm.model.PlayerState;

/** Clé de fin de tour, indépendante des identifiants et de l'ordre des actions. */
record TacticalPosition(TacticalPosition.Side ally, TacticalPosition.Side enemy) {
    static TacticalPosition of(GameState state) {
        return new TacticalPosition(side(state.ally()), side(state.enemy()));
    }

    private static Side side(PlayerState side) {
        CreatureKey[] creatures = new CreatureKey[side.board.size()];
        for (int i = 0; i < creatures.length; i++) {
            var creature = side.board.get(i);
            creatures[i] = new CreatureKey(creature.attack(), creature.defense(), creature.abilities(),
                    creature.cost());
        }
        int[] cards = new int[side.hand.size()];
        for (int i = 0; i < cards.length; i++) {
            cards[i] = side.hand.get(i).definition().number();
        }
        Arrays.sort(creatures);
        Arrays.sort(cards);
        return new Side(side.health, side.mana, side.rune, side.nextDraw, side.runeDraw,
                Arrays.asList(creatures), new Cards(cards));
    }

    record Side(int health, int mana, int rune, int nextDraw, int runeDraw,
                java.util.List<CreatureKey> creatures, Cards cards) {}

    record CreatureKey(int attack, int defense, int abilities, int cost) implements Comparable<CreatureKey> {
        @Override
        public int compareTo(CreatureKey other) {
            int order = Integer.compare(attack, other.attack);
            if (order == 0) order = Integer.compare(defense, other.defense);
            if (order == 0) order = Integer.compare(abilities, other.abilities);
            return order != 0 ? order : Integer.compare(cost, other.cost);
        }
    }

    record Cards(int[] numbers) {
        @Override
        public boolean equals(Object other) {
            return other instanceof Cards cards && Arrays.equals(numbers, cards.numbers);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(numbers);
        }
    }
}
