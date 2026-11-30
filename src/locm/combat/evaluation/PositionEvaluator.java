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
        var nextDraw = healthRules.resolveDraw(state.defender(), nextPly);
        int defenderHealthAfterDraw = nextDraw.health();
        if (defenderHealthAfterDraw == 0) {
            // Le joueur qui va piocher perd avant de pouvoir réagir. Le score place cette
            // victoire après un KO immédiat, mais devant une simple amélioration du plateau.
            int outcome = state.active() == 0 ? 1 : -1;
            return new CombatScore(outcome, -nextPly * outcome, 0, 0, 0);
        }

        int margin = ally.health - threats.totalAttack(enemy);
        if (margin <= 3 && ally.hasGuard()) {
            margin = ally.health - threats.nextAttack(enemy, ally);
        }
        // Des marges proches restent dans le même groupe. Une fois bien à l'abri, soigner
        // quelques PV supplémentaires ne doit pas systématiquement passer devant un bon échange.
        int safety = margin <= 0 ? -2 : margin <= 3 ? -1 : 0;
        if (state.active() == 1 && defenderHealthAfterDraw < ally.health) {
            safety--;
        }

        // Le score de plateau inclut ce que chaque camp peut encore faire avec ses objets connus.
        // Un petit gain immédiat peut ainsi être compensé par une réponse conservée en main.
        int board = boardValue(ally, enemy, state.active() == 0, false)
                - boardValue(enemy, ally, state.active() == 1, true)
                + heldCardValue(ally) - heldCardValue(enemy);
        int ownDraw = state.active() == 1 ? nextDraw.cardsDrawn()
                : healthRules.resolveDraw(ally, nextPly + 1).cardsDrawn();
        if (ally.handSize() < 6) {
            board += 3 * Math.max(0, Math.min(ownDraw, ally.nextDraw - ally.runeDraw) - 1);
        }
        // À plateau égal, les PV et les cartes se comparent dans le même score. Si on mettait
        // la pioche dans le score du plateau, une rune cassée bloquerait toujours les dégâts
        // directs, même si les créatures restent dans exactement la même position.
        int projectedEnemyHealth = state.active() == 0 ? defenderHealthAfterDraw : enemy.health;
        int ownCards = ally.handSize() + ownDraw;
        int enemyCards = enemy.handSize() + Math.min(enemy.deck, enemy.nextDraw - enemy.runeDraw);
        int runePenalty = 0;
        if (enemy.runeDraw > 0 && enemy.handSize() < 2) {
            int actualDraw = state.active() == 0 ? nextDraw.cardsDrawn()
                    : healthRules.resolveDraw(enemy, nextPly + 1).cardsDrawn();
            int bonusDraw = Math.max(0, actualDraw - (enemy.nextDraw - enemy.runeDraw));
            runePenalty = (2 - enemy.handSize()) * bonusDraw;
        }
        int pressure = (30 - projectedEnemyHealth) * 4 + Math.min(ally.health, 30) * 3
                + 2 * ownCards - enemyCards - runePenalty;
        return new CombatScore(0, 0, safety, board, pressure);
    }

    private int boardValue(PlayerState side, PlayerState opponent, boolean opponentActsFirst, boolean enemy) {
        int value = 0;
        // La plus petite attaque positive donne une estimation du coût pour faire sauter Ward.
        int lightestHit = Integer.MAX_VALUE;
        boolean guarded = opponent.hasGuard();
        boolean lethalThreat = false;
        boolean lightAttackTarget = false;
        boolean protectedByGuard = side.hasGuard();
        for (CreatureState threat : opponent.board) {
            lethalThreat |= threat.attack() > 0 && threat.has(Ability.LETHAL);
            lightAttackTarget |= (!guarded || threat.has(Ability.GUARD))
                    && (threat.has(Ability.WARD) || (threat.has(Ability.LETHAL) && threat.defense() == 1));
            if (threat.attack() > 0) {
                lightestHit = Math.min(lightestHit, threat.attack());
            }
        }
        for (CreatureState creature : side.board) {
            int attack = creature.attack();
            int defense = creature.defense();
            value += 4 + 4 * attack + 3 * defense;
            if (attack == 0) {
                value -= creature.has(Ability.GUARD) ? 2 : 3;
            }
            if (attack == 1 && lightAttackTarget) {
                value += 2;
            }
            if (creature.has(Ability.GUARD)) {
                value += threats.guardValue(creature, side, opponent);
            }
            if (creature.has(Ability.WARD)) {
                value += wardValue(creature, side, opponent, lightestHit, opponentActsFirst, enemy);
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
                boolean exposedSummon = opponentActsFirst && creature.summoned() && !creature.attacked()
                        && threats.easyKnockout(creature, side, opponent, true);
                value += exposedSummon ? -1 : 4 + Math.min(12, 2 * extraDefense);
            }
            value += threats.attackAbilityValue(creature, side, opponent, guarded, opponentActsFirst, enemy);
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

    private int wardValue(CreatureState target, PlayerState side, PlayerState opponent, int lightestHit,
                          boolean opponentActsFirst, boolean enemy) {
        if (lightestHit == Integer.MAX_VALUE || (side.hasGuard() && !target.has(Ability.GUARD))) {
            return 3;
        }
        int value = 3 + Math.min(lightestHit, 6);
        if (!enemy && opponentActsFirst) {
            CreatureState unshielded = target.withStats(target.attack(), target.defense(),
                    Ability.WARD.removeFrom(target.abilities()));
            if (threats.easyKnockout(unshielded, side, opponent, false)
                    && !threats.easyKnockout(target, side, opponent, false)) {
                return value + 4;
            }
        }
        if (enemy) {
            for (CreatureState attacker : opponent.board) {
                boolean knocksOut = attacker.attack() >= target.defense()
                        || (attacker.attack() > 0 && attacker.has(Ability.LETHAL));
                boolean survives = attacker.has(Ability.WARD)
                        || (attacker.defense() > target.attack()
                            && (target.attack() == 0 || !target.has(Ability.LETHAL)));
                if (knocksOut && survives) {
                    // Un coup faible peut ouvrir un retrait sans sacrifier notre attaquant.
                    return Math.max(value, opponentActsFirst ? 11 : 10);
                }
            }
        }
        return value;
    }

    // Un objet conservé garde une valeur selon son coût, ses malus et les facultés qu'il retire.
    // Le plafond limite le bonus de stockage. Un objet joué quitte la main et perd ce crédit.
    private int heldCardValue(PlayerState side) {
        int value = 0;
        int bestAnswer = 0;
        int reserves = 0;
        for (var instance : side.hand) {
            var item = instance.definition();
            if (item.type() == CardType.RED || item.type() == CardType.BLUE) {
                int effects = Math.min(8, 2 * Math.max(0, -item.defense()))
                        + Math.min(4, Math.max(0, -item.attack()));
                int abilities = (item.has(Ability.LETHAL) ? 2 : 0) + (item.has(Ability.WARD) ? 2 : 0)
                        + (item.has(Ability.GUARD) ? 1 : 0) + (item.has(Ability.BREAKTHROUGH) ? 1 : 0);
                int answer = Math.max(1, 5 + effects + abilities - item.cost());
                if (item.cost() == 0) {
                    reserves += 4;
                }
                // Un retrait universel garde sa valeur même avec d'autres objets en main.
                // Son plafond de défense n'est utile qu'une fois : une part du crédit est mutualisée.
                if (item.defense() <= -8 && item.has(Ability.WARD)) {
                    answer += 8;
                }
                bestAnswer = Math.max(bestAnswer, answer);
                value += answer;
            } else if (item.type() == CardType.GREEN) {
                int stats = 4 * Math.max(0, item.attack()) + 3 * Math.max(0, item.defense());
                int abilities = 4 * Integer.bitCount(item.abilities());
                reserves += Math.max(2, 4 + stats + abilities - item.cost());
            } else if (item.has(Ability.CHARGE)
                    && item.attack() <= 1 && item.defense() <= 2 && item.cost() <= 1) {
                // Une petite Charge en main peut casser Ward ou compléter un retrait au bon moment.
                reserves += 15 - 2 * item.cost();
            } else if (item.cost() == 0) {
                reserves += 6 + 4 * item.attack() + 3 * item.defense();
            }
        }
        return bestAnswer + Math.min(12, (value - bestAnswer) / 2) + reserves;
    }

}
