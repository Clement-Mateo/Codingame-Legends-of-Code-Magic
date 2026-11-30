package locm.combat.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import locm.combat.rules.TurnTransition;
import locm.draft.DraftEvaluator;
import locm.draft.DraftState;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardType;
import locm.model.GameState;

/** Construit une hypothèse déterministe à partir des offres réellement communes aux deux joueurs. */
public final class OpponentModel {
    private final DraftEvaluator evaluator = new DraftEvaluator();
    private final TurnTransition turns = new TurnTransition();

    public HiddenScenario visible(GameState root) {
        return new HiddenScenario("visible", List.of(), List.of(), List.of(), root.ally().deck, root.enemy().deck);
    }

    public HiddenScenario sampled(GameState root, DraftState draft) {
        // La graine dépend du demi-tour pour rendre l'hypothèse reproductible à position égale.
        Random random = new Random(20261128L + root.ply());
        List<CardDefinition> allyDeck = draft.remainingDeck();
        Collections.shuffle(allyDeck, random);
        List<List<CardDefinition>> offers = draft.offers();
        Set<Integer> assigned = reservedOffers(draft);
        Set<Integer> revealedNumbers = draft.enemyRevealed().keySet();

        List<CardDefinition> enemyCards = new ArrayList<>();
        for (int i = 0; i < offers.size(); i++) {
            if (assigned.contains(i)) {
                continue;
            }
            CardDefinition best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (CardDefinition card : offers.get(i)) {
                // Le bruit permet un style de draft différent du nôtre. Un numéro déjà vu
                // reste possible si une autre offre contenait un deuxième exemplaire.
                double desirability = evaluator.intrinsic(card) + evaluator.abilityValue(card)
                        + random.nextDouble() * 4 + (revealedNumbers.contains(card.number()) ? 0.6 : 0);
                if (desirability > bestScore) {
                    best = card;
                    bestScore = desirability;
                }
            }
            if (best != null) {
                enemyCards.add(best);
            }
        }
        Collections.shuffle(enemyCards, random);
        int totalAvailable = Math.min(enemyCards.size(), root.enemy().handSize() + root.enemy().deck);
        int guessedHand = Math.min(totalAvailable, root.enemy().hiddenHand);
        return new HiddenScenario("cartes plausibles", List.copyOf(enemyCards.subList(0, guessedHand)),
                List.copyOf(allyDeck), List.copyOf(enemyCards.subList(guessedHand, totalAvailable)),
                root.ally().deck, root.enemy().deck);
    }

    public List<HiddenScenario> counters(GameState root, DraftState draft) {
        if (root.enemy().hiddenHand == 0 && (root.enemy().deck == 0 || root.enemy().nextDraw == 0)) {
            return List.of();
        }
        // Une carte menaçante doit pouvoir être jouée avec le mana du prochain tour adverse.
        int mana = turns.next(root, List.of()).actor().mana;
        boolean hasAttacker = root.enemy().board.stream().anyMatch(card -> card.attack() > 0);
        boolean hasPierce = root.enemy().board.stream().anyMatch(card -> card.has(Ability.BREAKTHROUGH));
        var used = reservedOffers(draft);
        CardDefinition burst = null;
        CardDefinition disruption = null;
        int burstScore = 0;
        int disruptionScore = 0;
        for (int index = 0; index < draft.offers().size(); index++) {
            if (used.contains(index)) {
                continue;
            }
            for (CardDefinition card : draft.offers().get(index)) {
                if (card.cost() > mana) {
                    continue;
                }
                int damage = Math.max(0, -card.enemyHealth()) * 3;
                if (card.type() == CardType.CREATURE && card.has(Ability.CHARGE)) {
                    damage += card.attack() * 3;
                } else if (card.type() == CardType.GREEN && hasAttacker) {
                    damage += Math.max(0, card.attack()) * (hasPierce ? 6 : 3);
                    if (card.has(Ability.BREAKTHROUGH)) {
                        damage += 4;
                    }
                } else if (card.type() == CardType.BLUE) {
                    damage += Math.max(0, -card.defense()) * 3;
                }
                int obstruction = disruptionValue(card, root);
                if (damage > 0 && damage * 2 - card.cost() > burstScore) {
                    burst = card;
                    burstScore = damage * 2 - card.cost();
                }
                if (obstruction > 0 && obstruction * 2 - card.cost() > disruptionScore) {
                    disruption = card;
                    disruptionScore = obstruction * 2 - card.cost();
                }
            }
        }
        List<HiddenScenario> result = new ArrayList<>(2);
        if (burst != null) {
            result.add(counter(root, "dégâts", burst));
        }
        if (disruption != null && !disruption.equals(burst)) {
            result.add(counter(root, "retrait/obstacle", disruption));
        }
        return result;
    }

    private int disruptionValue(CardDefinition card, GameState root) {
        if (card.type() == CardType.CREATURE && card.has(Ability.GUARD) && !root.ally().board.isEmpty()) {
            return 4 + card.defense() + (card.has(Ability.WARD) ? 4 : 0);
        }
        if ((card.type() == CardType.RED || card.type() == CardType.BLUE) && !root.ally().board.isEmpty()) {
            return Math.min(10, Math.max(0, -card.defense()))
                    + (card.has(Ability.GUARD) || card.has(Ability.WARD) ? 4 : 0);
        }
        return 0;
    }

    private HiddenScenario counter(GameState root, String role, CardDefinition card) {
        // Une seule menace par scénario. Les autres cartes gardent leur place inconnue.
        // Avec une main vide, la carte ne peut apparaître qu'à la première pioche.
        boolean inHand = root.enemy().hiddenHand > 0;
        return new HiddenScenario(role + " #" + card.number(), inHand ? List.of(card) : List.of(),
                List.of(), inHand ? List.of() : List.of(card), root.ally().deck, root.enemy().deck);
    }

    private Set<Integer> reservedOffers(DraftState draft) {
        Set<Integer> assigned = new HashSet<>();
        List<List<CardDefinition>> offers = draft.offers();
        // Une offre utilisée pour expliquer une carte déjà jouée n'est plus disponible.
        for (Map.Entry<Integer, Integer> entry : draft.enemyRevealed().entrySet()) {
            int reserved = 0;
            for (int i = 0; i < offers.size() && reserved < entry.getValue(); i++) {
                if (assigned.contains(i)) {
                    continue;
                }
                for (CardDefinition card : offers.get(i)) {
                    if (card.number() == entry.getKey()) {
                        assigned.add(i);
                        reserved++;
                        break;
                    }
                }
            }
        }
        return assigned;
    }
}
