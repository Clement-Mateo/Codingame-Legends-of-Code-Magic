package locm.combat.search;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import locm.draft.DraftState;
import locm.model.CardDefinition;
import locm.model.GameState;

/** Part de nos picks et corrige cette hypothèse à chaque carte adverse révélée. */
public final class OpponentModel {
    public HiddenScenario visible(GameState root) {
        return new HiddenScenario("visible", List.of(), List.of(), List.of(), root.ally().deck, root.enemy().deck);
    }

    public HiddenScenario sampled(GameState root, DraftState draft) {
        Random random = new Random(20261128L + root.ply());
        List<CardDefinition> allyDeck = draft.remainingDeck();
        List<CardDefinition> enemyCards = remainingEnemyCards(draft);
        Collections.shuffle(allyDeck, random);
        Collections.shuffle(enemyCards, random);

        int totalAvailable = Math.min(enemyCards.size(), root.enemy().hiddenHand + root.enemy().deck);
        int guessedHand = Math.min(totalAvailable, root.enemy().hiddenHand);
        return new HiddenScenario("deck miroir corrigé", List.copyOf(enemyCards.subList(0, guessedHand)),
                List.copyOf(allyDeck), List.copyOf(enemyCards.subList(guessedHand, totalAvailable)),
                root.ally().deck, root.enemy().deck);
    }

    private List<CardDefinition> remainingEnemyCards(DraftState draft) {
        List<CardDefinition> picks = draft.chosenCards();
        List<List<CardDefinition>> offers = draft.offers();
        int[] playedByOffer = new int[picks.size()];
        Arrays.fill(playedByOffer, -1);
        int unknown = 0;
        for (var entry : draft.enemyRevealed().entrySet()) {
            for (int copy = 0; copy < entry.getValue(); copy++) {
                if (!assign(entry.getKey(), offers, picks, playedByOffer, new boolean[picks.size()])) {
                    unknown++;
                }
            }
        }

        List<CardDefinition> remaining = new ArrayList<>();
        for (int index = 0; index < picks.size(); index++) {
            if (playedByOffer[index] == -1) {
                remaining.add(picks.get(index));
            }
        }
        // Une observation absente des offres réduit la confiance dans le miroir.
        // Ne jamais réinjecter comme carte cachée un exemplaire qu'on sait déjà joué.
        while (unknown-- > 0 && !remaining.isEmpty()) {
            remaining.remove(remaining.size() - 1);
        }
        return remaining;
    }

    private boolean assign(int number, List<List<CardDefinition>> offers, List<CardDefinition> picks,
                           int[] playedByOffer, boolean[] visited) {
        for (int index = 0; index < picks.size(); index++) {
            if (!visited[index] && picks.get(index).number() == number && playedByOffer[index] == -1) {
                playedByOffer[index] = number;
                return true;
            }
        }
        for (int index = 0; index < picks.size(); index++) {
            if (visited[index] || offers.get(index).stream().noneMatch(card -> card.number() == number)) {
                continue;
            }
            visited[index] = true;
            int previous = playedByOffer[index];
            // Si la place est prise, déplacer la carte qui l'occupe vers une autre offre compatible.
            if (previous == -1 || assign(previous, offers, picks, playedByOffer, visited)) {
                playedByOffer[index] = number;
                return true;
            }
        }
        return false;
    }
}
