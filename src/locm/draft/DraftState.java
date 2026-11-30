package locm.draft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.CardType;

/** Mémoire de la partie réelle, consultée par le draft et par les scénarios du combat. */
public final class DraftState {
    private final List<CardDefinition> picks = new ArrayList<>();
    private final List<List<CardDefinition>> offers = new ArrayList<>();
    private final Map<Integer, CardDefinition> seenInHand = new HashMap<>();
    private final Map<Integer, Integer> enemyRevealed = new LinkedHashMap<>();
    private final int[] creatureCurve = new int[13];
    private final int[] manaCurve = new int[13];
    private int creatures;
    private int removals;

    public void record(List<CardDefinition> offer, CardDefinition chosen) {
        offers.add(List.copyOf(offer));
        picks.add(chosen);
        manaCurve[chosen.cost()]++;
        if (chosen.type() == CardType.CREATURE) {
            creatures++;
            creatureCurve[chosen.cost()]++;
        } else if (chosen.type() != CardType.GREEN && chosen.defense() <= -2) {
            removals++;
        }
    }

    public int picks() {
        return picks.size();
    }

    public int creatures() {
        return creatures;
    }

    public int removals() {
        return removals;
    }

    public int creaturesAt(int cost) {
        return creatureCurve[cost];
    }

    public int cardsBetween(int minimum, int maximum) {
        int total = 0;
        for (int cost = minimum; cost <= maximum; cost++) {
            total += manaCurve[cost];
        }
        return total;
    }

    public List<List<CardDefinition>> offers() {
        return offers;
    }

    public List<CardDefinition> chosenCards() {
        return List.copyOf(picks);
    }

    public Map<Integer, Integer> enemyRevealed() {
        return enemyRevealed;
    }

    // Un identifiant de main ne révèle qu'un exemplaire, même si cet exemplaire reste visible dix tours.
    public void observe(List<CardInstance> hand, List<Integer> played) {
        for (CardInstance card : hand) {
            seenInHand.putIfAbsent(card.id(), card.definition());
        }
        for (int number : played) {
            enemyRevealed.merge(number, 1, Integer::sum);
        }
    }

    /** Reconstitue les pioches possibles en retirant un exemplaire par carte déjà observée en main. */
    public List<CardDefinition> remainingDeck() {
        List<CardDefinition> remaining = new ArrayList<>(picks);
        for (CardDefinition card : seenInHand.values()) {
            remaining.remove(card);
        }
        return remaining;
    }
}
