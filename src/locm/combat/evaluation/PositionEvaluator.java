package locm.combat.evaluation;

import locm.combat.rules.HealthRules;
import locm.model.Ability;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Évalue la position à la fin d'un tour, et donne une estimation légère pour trier les actions. */
public final class PositionEvaluator {
    private final ThreatEvaluator threats = new ThreatEvaluator();
    private final HealthRules healthRules = new HealthRules();

    public CombatScore evaluate(GameState state) {
        int winner = state.winner();
        if (winner >= 0) {
            int outcome = winner == 0 ? 1 : -1;
            return new CombatScore(outcome, -state.ply() * outcome, 0, 0, 0);
        }

        PlayerState ally = state.ally();
        PlayerState enemy = state.enemy();
        int nextPly = state.ply() + 1;
        int defenderHealthAfterDraw = healthRules.healthAfterDraw(state.defender(), nextPly);
        if (defenderHealthAfterDraw == 0) {
            // Le joueur qui va piocher perd avant de pouvoir réagir. Le score place cette
            // victoire après un KO immédiat, mais devant une simple amélioration du plateau.
            int outcome = state.active() == 0 ? 1 : -1;
            return new CombatScore(outcome, -nextPly * outcome, 0, 0, 0);
        }

        int margin = ally.health - threats.nextAttack(enemy, ally);
        // Des marges proches restent dans le même groupe. Une fois bien à l'abri, soigner
        // quelques PV supplémentaires ne doit pas systématiquement passer devant un bon échange.
        int safety = margin <= 0 ? -2 : margin <= 3 ? -1 : 0;
        if (state.active() == 1 && defenderHealthAfterDraw < ally.health) {
            safety--;
        }

        // Le score de plateau inclut ce que chaque camp peut encore faire avec ses objets connus.
        // Un petit gain immédiat peut ainsi être compensé par une réponse conservée en main.
        int board = boardValue(ally, enemy) - boardValue(enemy, ally)
                + heldCardValue(ally) - heldCardValue(enemy);
        // À plateau égal, les PV et les cartes se comparent dans le même score. Si on mettait
        // la pioche dans le score du plateau, une rune cassée bloquerait toujours les dégâts
        // directs, même si les créatures restent dans exactement la même position.
        // Les cartes adverses disponibles valent un point. La pioche bonus due aux runes
        // ne coûte aucun point tant qu'elle est en attente. Si une carte devient jouable,
        // la réponse simulée peut quand même révéler un vrai risque pour notre plateau.
        int projectedEnemyHealth = state.active() == 0 ? defenderHealthAfterDraw : enemy.health;
        int ownCards = ally.handSize() + Math.min(ally.deck, ally.nextDraw);
        int enemyCards = enemy.handSize() + Math.min(enemy.deck, enemy.nextDraw - enemy.runeDraw);
        int pressure = (30 - projectedEnemyHealth) * 4 + Math.min(ally.health, 30) * 3
                + 2 * ownCards - enemyCards;
        return new CombatScore(0, 0, safety, board, pressure);
    }

    private int boardValue(PlayerState side, PlayerState opponent) {
        int value = 0;
        // La plus petite attaque positive donne une estimation du coût pour faire sauter Ward.
        int lightestHit = Integer.MAX_VALUE;
        boolean guarded = false;
        boolean lethalThreat = false;
        boolean protectedByGuard = hasGuard(side);
        for (CreatureState threat : opponent.board) {
            guarded |= threat.has(Ability.GUARD);
            lethalThreat |= threat.attack() > 0 && threat.has(Ability.LETHAL);
            if (threat.attack() > 0) {
                lightestHit = Math.min(lightestHit, threat.attack());
            }
        }
        for (CreatureState creature : side.board) {
            int attack = creature.attack();
            int defense = creature.defense();
            value += 4 + 4 * attack + 3 * defense;
            if (creature.has(Ability.GUARD)) {
                value += threats.guardValue(creature, side, opponent);
            }
            if (creature.has(Ability.WARD)) {
                value += 3 + (lightestHit == Integer.MAX_VALUE ? 0 : Math.min(lightestHit, 6));
            }
            if (attack > 0 && creature.has(Ability.LETHAL)) {
                // Lethal vaut surtout pour les cibles que l'attaque ordinaire ne tuerait pas.
                // On tient compte des gardes et d'un bouclier actif, sans simuler une suite d'attaques.
                int extraDefense = 0;
                for (CreatureState target : opponent.board) {
                    if ((!guarded || target.has(Ability.GUARD)) && !target.has(Ability.WARD)) {
                        extraDefense = Math.max(extraDefense, target.defense() - attack);
                    }
                }
                value += 4 + Math.min(12, 2 * extraDefense);
            }
            value += threats.attackAbilityValue(creature, side, opponent, guarded);
            // Une grosse invocation sans attaque immédiate expose sa défense au Lethal adverse.
            // Un garde allié ou Ward peut empêcher cet échange à un seul coup.
            if (lethalThreat && creature.summoned() && !creature.has(Ability.CHARGE)
                    && !creature.has(Ability.WARD) && (creature.has(Ability.GUARD) || !protectedByGuard)) {
                value -= Math.min(18, 3 * Math.max(0, attack + defense - 7));
            }
            if (creature.summoned() && !creature.has(Ability.CHARGE) && !creature.has(Ability.WARD)
                    && (creature.has(Ability.GUARD) || !protectedByGuard)) {
                int exposure = 0;
                for (CreatureState threat : opponent.board) {
                    if (threat.has(Ability.BREAKTHROUGH) && threat.attack() >= 6
                            && (threat.has(Ability.WARD) || attack == 0
                                || (!creature.has(Ability.LETHAL) && attack < threat.defense()))) {
                        exposure = Math.max(exposure, threat.attack() - defense);
                    }
                }
                // Une invocation fragile qui peut mourir avant d'agir vaut moins si elle laisse aussi passer la Percée.
                value -= Math.min(18, 2 * exposure);
            }
        }
        return value;
    }

    // Un objet conservé garde une valeur selon son coût, ses malus et les facultés qu'il retire.
    // Le plafond limite le bonus de stockage. Un objet joué quitte la main et perd ce crédit.
    private int heldCardValue(PlayerState side) {
        int value = 0;
        int bestAnswer = 0;
        int charges = 0;
        for (var instance : side.hand) {
            var item = instance.definition();
            if (item.type() == CardType.RED || item.type() == CardType.BLUE) {
                int effects = Math.min(8, 2 * Math.max(0, -item.defense()))
                        + Math.min(4, Math.max(0, -item.attack()));
                int abilities = (item.has(Ability.LETHAL) ? 2 : 0) + (item.has(Ability.WARD) ? 2 : 0)
                        + (item.has(Ability.GUARD) ? 1 : 0) + (item.has(Ability.BREAKTHROUGH) ? 1 : 0);
                int answer = Math.max(1, 5 + effects + abilities - item.cost());
                // Un retrait universel garde sa valeur même avec d'autres objets en main.
                // Son plafond de défense n'est utile qu'une fois : une part du crédit est mutualisée.
                if (item.defense() <= -8 && item.has(Ability.WARD)) {
                    answer += 8;
                }
                bestAnswer = Math.max(bestAnswer, answer);
                value += answer;
            } else if (item.type() == CardType.CREATURE && item.has(Ability.CHARGE)
                    && item.attack() == 1 && item.defense() <= 2 && item.cost() <= 1) {
                // Une petite Charge en main peut casser Ward ou compléter un retrait au bon moment.
                charges += 13 - 2 * item.cost();
            }
        }
        return bestAnswer + Math.min(12, (value - bestAnswer) / 2) + Math.min(20, charges);
    }

    private boolean hasGuard(PlayerState side) {
        for (CreatureState creature : side.board) {
            if (creature.has(Ability.GUARD)) {
                return true;
            }
        }
        return false;
    }
}
