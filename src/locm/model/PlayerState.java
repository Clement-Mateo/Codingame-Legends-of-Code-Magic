package locm.model;

import java.util.ArrayList;
import java.util.List;

/**
 * Ressources d'un joueur dans une branche. Le simulateur possède sa copie des deux listes.
 * Une carte inconnue réserve une place en main même si elle ne peut pas générer d'action.
 */
public final class PlayerState {
    public static final int BOARD_LIMIT = 6;
    public static final int HAND_LIMIT = 8;

    public int health;
    public int mana;
    public int maxMana;
    public int deck;
    public int rune;
    public int nextDraw;
    // Part de la prochaine pioche due aux runes cassées dans cette simulation.
    public int runeDraw;
    // Nombre de cartes dont on connaît l'existence sans connaître la définition.
    public int hiddenHand;
    public boolean bonusMana;
    public final List<CardInstance> hand;
    public final List<CreatureState> board;

    public PlayerState(int health, int mana, int deck, int rune, int nextDraw) {
        this.health = health;
        this.mana = mana;
        this.maxMana = mana;
        this.deck = deck;
        this.rune = rune;
        this.nextDraw = nextDraw;
        hand = new ArrayList<>();
        board = new ArrayList<>();
    }

    private PlayerState(PlayerState original) {
        health = original.health;
        mana = original.mana;
        maxMana = original.maxMana;
        deck = original.deck;
        rune = original.rune;
        nextDraw = original.nextDraw;
        runeDraw = original.runeDraw;
        hiddenHand = original.hiddenHand;
        bonusMana = original.bonusMana;
        // Les cartes et créatures sont immuables. Il suffit de dupliquer les listes elles-mêmes.
        hand = new ArrayList<>(original.hand);
        board = new ArrayList<>(original.board);
    }

    public PlayerState copy() {
        return new PlayerState(this);
    }

    public int handSize() {
        return hand.size() + hiddenHand;
    }

    public boolean hasGuard() {
        for (CreatureState creature : board) {
            if (creature.has(Ability.GUARD)) {
                return true;
            }
        }
        return false;
    }

    public CardInstance card(int id) {
        for (CardInstance card : hand) {
            if (card.id() == id) {
                return card;
            }
        }
        throw new IllegalArgumentException("Carte absente de la main : " + id);
    }

    public CreatureState creature(int id) {
        return board.get(creatureIndex(id));
    }

    // On range le plateau par identifiant pour reconnaître les invocations indépendantes A/B et B/A.
    public void addCreature(CreatureState creature) {
        int index = 0;
        while (index < board.size() && board.get(index).id() < creature.id()) {
            index++;
        }
        board.add(index, creature);
    }

    /** Remplace les statistiques d'une créature existante ou la retire si sa défense est épuisée. */
    public void updateCreature(CreatureState creature) {
        int index = creatureIndex(creature.id());
        if (creature.defense() <= 0) {
            board.remove(index);
        } else {
            board.set(index, creature);
        }
    }

    private int creatureIndex(int id) {
        for (int index = 0; index < board.size(); index++) {
            if (board.get(index).id() == id) {
                return index;
            }
        }
        throw new IllegalArgumentException("Créature absente du plateau : " + id);
    }
}
