package locm.draft;

import java.util.ArrayList;
import java.util.List;
import locm.model.CardDefinition;

/** Sélectionne un indice de l'offre et mémorise la carte choisie pour les prochains picks. */
public final class DraftStrategy {
    private final DraftEvaluator evaluator = new DraftEvaluator();

    public DraftChoice choose(List<CardDefinition> offer, DraftState deck) {
        return choose(offer, deck, Long.MAX_VALUE);
    }

    public DraftChoice choose(List<CardDefinition> offer, DraftState deck, long deadline) {
        List<DraftScore> scores = new ArrayList<>(offer.size());
        int best = 0;
        for (int i = 0; i < offer.size(); i++) {
            if (i > 0 && scores.get(best).total() != Double.NEGATIVE_INFINITY
                    && System.nanoTime() >= deadline) {
                break;
            }
            DraftScore score = evaluator.evaluate(offer.get(i), deck);
            scores.add(score);
            if (score.total() > scores.get(best).total()) {
                best = i;
            }
        }
        deck.record(offer, offer.get(best));
        return new DraftChoice(best, scores);
    }
}
