package locm.draft;

import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardType;

/** Évalue une carte dans son offre, puis ajuste sa valeur au deck déjà construit. */
public final class DraftEvaluator {
    // La fenêtre où une carte devient jouable est différente à 7, 9 ou 12 mana.
    private static final double[] TARGET_CREATURES = {1, 3, 6, 6, 4, 3, 2, 1, 0.8, 0.5, 0.3, 0.2, 0.2};

    public DraftScore evaluate(CardDefinition card, DraftState deck) {
        double base = intrinsic(card);
        double abilities = abilityValue(card);
        double progress = deck.picks() / 30.0;
        double curve = 0;
        double balance;
        double flexibility = 0;
        double creatureDeficit = deck.picks() * 0.78 - deck.creatures();

        if (card.type() == CardType.CREATURE) {
            int cost = card.cost();
            int chosen = deck.creaturesAt(cost);
            double expected = TARGET_CREATURES[cost] * progress;
            // La pénalité d'excès est plus forte que le bonus d'un manque. On évite ainsi de
            // surpayer une carte médiocre juste pour remplir une case de la courbe.
            curve = Math.max(-4.0, Math.min(2.5, (expected - chosen) * (1.0 + progress)));
            if (cost == 2 || cost == 3) {
                curve += 0.7 + Math.max(0, expected - chosen) * 0.30;
            }
            if (cost >= 7) {
                // Le bonus des synergies perd de la valeur si la carte attend en main. La
                // saturation de la courbe et un deuxième très gros pick aggravent ce coût.
                abilities *= 1.0 - 0.10 * (cost - 7);
                curve -= Math.max(0, deck.expensiveCreatures() - 1) * (0.40 + 0.15 * (cost - 7));
                if (cost >= 10) {
                    curve -= 0.45 * (cost - 9)
                            + 1.5 * (deck.creaturesAt(10) + deck.creaturesAt(11) + deck.creaturesAt(12));
                }
            }
            balance = 1.3 + Math.max(-2.5, Math.min(4, creatureDeficit));
        } else {
            balance = -Math.max(-1.5, Math.min(4, creatureDeficit));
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
        return new DraftScore(base, abilities, curve, balance, flexibility);
    }

    // Ce socle est aussi utilisable pour estimer ce que l'adversaire a pu choisir dans chaque offre.
    public double intrinsic(CardDefinition card) {
        double effects = card.selfHealth() * 0.28 - card.enemyHealth() * 0.38 + card.draw() * 1.65;
        return switch (card.type()) {
            case CREATURE -> 5.0 + 0.95 * card.attack() + 0.75 * card.defense()
                    - 1.52 * card.cost() + effects - (card.attack() == 0 ? 1.5 : 0);
            case GREEN -> 3.5 + 0.9 * card.attack() + 0.65 * card.defense() - 1.3 * card.cost() + effects;
            case RED, BLUE -> 3.3 - 0.75 * card.attack() - 1.05 * card.defense() - 1.3 * card.cost() + effects;
        };
    }

    public double abilityValue(CardDefinition card) {
        if (card.type() != CardType.CREATURE) {
            // Sur un objet, les lettres désignent un gain allié ou un retrait adverse.
            return Integer.bitCount(card.abilities()) * (card.type() == CardType.GREEN ? 0.45 : 0.33);
        }
        int attack = card.attack();
        int defense = card.defense();
        double value = 0;
        if (card.has(Ability.GUARD)) {
            value += 0.8 + defense * 0.12;
        }
        if (card.has(Ability.CHARGE)) {
            value += attack * 0.33;
        }
        if (card.has(Ability.DRAIN)) {
            value += attack * 0.25;
        }
        if (card.has(Ability.BREAKTHROUGH)) {
            value += Math.max(0, attack - 2) * 0.2;
        }
        if (card.has(Ability.LETHAL) && attack > 0) {
            value += Math.max(0.8, 3 - attack * 0.37);
        }
        if (card.has(Ability.WARD)) {
            value += 1.25 + attack * 0.19;
            if (card.has(Ability.LETHAL) || card.has(Ability.GUARD)) {
                value += 0.8;
            }
        }
        return value;
    }
}
