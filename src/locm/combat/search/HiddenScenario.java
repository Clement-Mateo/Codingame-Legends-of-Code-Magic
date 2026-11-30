package locm.combat.search;

import java.util.List;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.GameState;
import locm.model.PlayerState;

/** Hypothèse cohérente de main et d'ordre de pioche, réutilisée pour comparer tous les plans du tour. */
public record HiddenScenario(String label, List<CardDefinition> enemyHand, List<CardDefinition> allyDeck,
                             List<CardDefinition> enemyDeck, int initialAllyDeck, int initialEnemyDeck) {
    public GameState prepare(GameState root) {
        if (enemyHand.isEmpty()) {
            return root;
        }
        GameState copy = root.copy();
        PlayerState enemy = copy.enemy();
        // Remplacer des emplacements inconnus par des exemplaires hypothétiques sans augmenter la taille de la main.
        int count = Math.min(enemy.hiddenHand, enemyHand.size());
        for (int i = 0; i < count; i++) {
            enemy.hand.add(new CardInstance(-100 - i, enemyHand.get(i)));
        }
        enemy.hiddenHand -= count;
        return copy;
    }

    public List<CardDefinition> drawsForNext(GameState current) {
        boolean ally = current.active() == 1;
        List<CardDefinition> cards = ally ? allyDeck : enemyDeck;
        // Le nombre de cartes déjà sorties fixe l'index de pioche dans chaque branche du scénario.
        int from = (ally ? initialAllyDeck : initialEnemyDeck) - current.defender().deck;
        return from >= cards.size() ? List.of() : cards.subList(from, cards.size());
    }
}
