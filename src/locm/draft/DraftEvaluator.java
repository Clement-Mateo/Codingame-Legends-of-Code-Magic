package locm.draft;

import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardType;

/** Évalue une carte dans son offre, puis ajuste sa valeur au deck déjà construit. */
public final class DraftEvaluator {
    private static final int POWER_ABILITIES = Ability.parse("WDBC");

    public DraftScore evaluate(CardDefinition card, DraftState deck) {
        if (card.number() == 116 && deck.chosenCards().stream().anyMatch(picked -> picked.number() == 116)) {
            return new DraftScore(Double.NEGATIVE_INFINITY, 0, 0, 0, 0);
        }
        double base = intrinsic(card);
        double abilities = abilityValue(card);
        int cost = card.cost();
        int first = cost <= 1 ? 0 : cost <= 3 ? 2 : cost <= 6 ? 4 : cost <= 8 ? 7 : 9;
        int last = first == 0 ? 1 : first == 2 ? 3 : first == 4 ? 6 : first == 7 ? 8 : 12;
        int alreadyPicked = deck.cardsBetween(first, last);
        double curve = switch (first) {
            case 0 -> 1.6 - Math.min(4, alreadyPicked) * 0.35;
            case 2 -> 1.2 - Math.min(8, alreadyPicked) * 0.18;
            case 4 -> 0.8 - Math.min(7, alreadyPicked) * 0.20;
            case 7 -> 0.4 - alreadyPicked * 0.65;
            default -> -1.2 - (cost - 9) * 0.55 - alreadyPicked * 1.5;
        };
        int items = deck.picks() - deck.creatures();
        double balance = 0;
        double flexibility = 0;

        if (card.type() == CardType.CREATURE) {
            if (cost <= 3) {
                balance += Math.max(0, 1.2 - 0.25 * (deck.creaturesAt(0)
                        + deck.creaturesAt(1) + deck.creaturesAt(2) + deck.creaturesAt(3)));
            }
            balance += Math.min(3, Math.max(0, items - deck.creatures()) * 0.6);
        } else {
            balance = Math.min(1.2, Math.max(0, 2 - items) * deck.picks() * 0.10)
                    - Math.min(3, Math.max(0, items - deck.creatures()) * 0.7);
            if (card.type() == CardType.GREEN) {
                flexibility -= 0.9; // Sans plateau allié, l'objet peut rester plusieurs tours en main.
            } else {
                if (card.defense() <= -2) {
                    flexibility += Math.max(0, 1.7 - deck.removals() * 0.55);
                }
                if (card.type() == CardType.BLUE) {
                    flexibility += 0.7; // L'option de cibler le joueur donne une utilisation de secours.
                }
            }
        }
        double synergy = 0;
        if (card.type() == CardType.CREATURE || card.type() == CardType.GREEN) {
            for (CardDefinition picked : deck.chosenCards()) {
                synergy += card.type() == CardType.GREEN ? greenSynergy(picked, card) : greenSynergy(card, picked);
            }
        }
        return new DraftScore(base, abilities, curve, balance, flexibility + Math.min(3.5, synergy));
    }

    public static double greenSynergy(CardDefinition creature, CardDefinition item) {
        return creature.type() == CardType.CREATURE
                ? greenSynergy(creature.attack(), creature.defense(), creature.abilities(), item) : 0;
    }

    public static double greenSynergy(int attack, int defense, int abilities, CardDefinition item) {
        if (item.type() != CardType.GREEN) {
            return 0;
        }
        if (attack == 0 && item.attack() > 0) {
            boolean usefulTarget = Ability.WARD.in(abilities) || defense >= 5 || Ability.CHARGE.in(abilities);
            return Math.min(3, item.attack()) * (usefulTarget ? 1.15 : 0.9);
        }
        if (attack >= 4 && ((defense <= 3 && item.defense() > 0)
                || (item.abilities() & ~abilities & POWER_ABILITIES) != 0)) {
            return 0.9;
        }
        return 0;
    }

    // Ce socle est aussi utilisable pour estimer ce que l'adversaire a pu choisir dans chaque offre.
    public double intrinsic(CardDefinition card) {
        double effects = card.selfHealth() * 0.28 - card.enemyHealth() * 0.38 + card.draw() * 1.65;
        return switch (card.type()) {
            case CREATURE -> 5.0 + 0.95 * card.attack() + 0.75 * card.defense()
                    - 1.52 * card.cost() + effects - (card.attack() == 0 ? 1.5 : 0);
            case GREEN -> 3.5 + 0.9 * card.attack() + 0.65 * card.defense() - 1.3 * card.cost() + effects;
            case RED, BLUE -> 3.3 - 0.75 * card.attack() - 1.05 * Math.max(-10, card.defense())
                    - 1.3 * card.cost() + effects;
        };
    }

    public double abilityValue(CardDefinition card) {
        if (card.type() != CardType.CREATURE) {
            // Sur un objet, les lettres désignent un gain allié ou un retrait adverse.
            boolean green = card.type() == CardType.GREEN;
            return Integer.bitCount(card.abilities()) * (green ? 0.45 : 0.33)
                    + (green && card.has(Ability.DRAIN) ? 1.5 : 0);
        }
        int attack = card.attack();
        int defense = card.defense();
        double value = 0;
        if (attack == 1) {
            value += 0.45;
        }
        if (card.has(Ability.GUARD)) {
            value += 0.8 + defense * 0.12;
        }
        if (card.has(Ability.CHARGE)) {
            value += attack * 0.33;
            if (card.cost() == 0) {
                value += 0.8;
            }
        }
        if (card.has(Ability.DRAIN)) {
            value += attack * 0.25;
        }
        if (card.has(Ability.BREAKTHROUGH)) {
            value += Math.max(0, attack - 2) * 0.2;
        }
        boolean valuableLethal = card.has(Ability.LETHAL) && attack > 0 && attack < 6;
        if (valuableLethal) {
            double lethal = Math.max(0.8, 3 - attack * 0.37);
            value += card.cost() <= 3 ? Math.max(lethal + 1.1, 1.5 + attack * 0.19) : lethal;
        }
        if (card.has(Ability.WARD)) {
            value += 1.25 + attack * 0.19;
            if (valuableLethal || card.has(Ability.GUARD)) {
                value += 0.8;
            }
        }
        return value;
    }
}
