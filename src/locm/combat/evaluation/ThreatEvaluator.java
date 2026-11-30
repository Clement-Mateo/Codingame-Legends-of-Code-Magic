package locm.combat.evaluation;

import locm.model.Ability;
import locm.model.CreatureState;
import locm.model.PlayerState;

/** Indices rapides pour trier les branches. La recherche vérifie les coups fatals action par action. */
public final class ThreatEvaluator {
    public int guardValue(CreatureState guard, PlayerState side, PlayerState opponent) {
        int pressure = 0;
        for (CreatureState threat : opponent.board) {
            pressure += threat.attack();
        }
        if (pressure == 0) {
            return 0;
        }
        int protectedValue = 0;
        for (CreatureState ally : side.board) {
            if (!ally.has(Ability.GUARD) && ally.attack() > 0) {
                boolean keyAbility = ally.has(Ability.DRAIN) || ally.has(Ability.BREAKTHROUGH)
                        || ally.has(Ability.LETHAL);
                protectedValue = Math.max(protectedValue, Math.max(0, ally.attack() - 2) + (keyAbility ? 3 : 0));
            }
        }
        // Le bonus dépend des dégâts à bloquer et des créatures réellement protégées.
        int danger = Math.max(0, pressure + 5 - side.health);
        return Math.min(guard.defense() + (guard.has(Ability.WARD) ? 2 : 0), danger + protectedValue);
    }
    public int boardThreat(PlayerState side, PlayerState opponent) {
        int threat = 0;
        boolean guarded = false;
        for (CreatureState target : opponent.board) {
            guarded |= target.has(Ability.GUARD);
        }
        for (CreatureState creature : side.board) {
            int attack = creature.attack();
            threat += 3 * attack;
            if (attack > 0 && creature.has(Ability.LETHAL)) {
                threat += 9;
            }
            threat += attackAbilityValue(creature, side, opponent, guarded);
            if (creature.has(Ability.GUARD)) {
                threat += 3;
            }
        }
        return threat;
    }

    int attackAbilityValue(CreatureState attacker, PlayerState side, PlayerState opponent, boolean guarded) {
        int attack = attacker.attack();
        int healing = attacker.has(Ability.DRAIN) ? Math.min(attack, Math.max(0, 30 - side.health)) : 0;
        boolean breakthrough = attacker.has(Ability.BREAKTHROUGH);
        if (attack == 0 || (healing == 0 && !breakthrough)) {
            return 0;
        }

        // Sans garde, une attaque au héros peut soigner. La Percée exige une cible sur le plateau.
        int best = guarded ? 0 : healing;
        for (CreatureState target : opponent.board) {
            if ((guarded && !target.has(Ability.GUARD)) || target.has(Ability.WARD)) {
                continue;
            }
            int excess = breakthrough ? Math.max(0, attack - target.defense()) : 0;
            // La Percée a plus de valeur quand l'attaquant conserve sa défense après l'échange.
            // Les dégâts réels sont résolus par le simulateur, même si la riposte tue l'attaquant.
            int retaliation = attacker.has(Ability.WARD) ? 0 : target.attack();
            if (retaliation > 0 && target.has(Ability.LETHAL)) {
                retaliation = attacker.defense();
            }
            int adjustedExcess = excess * (attacker.defense() + Math.max(0, attacker.defense() - retaliation))
                    / (2 * attacker.defense());
            best = Math.max(best, healing + adjustedExcess);
        }
        return best;
    }

    public int nextAttack(PlayerState attacker, PlayerState defender) {
        int attack = 0;
        for (CreatureState creature : attacker.board) {
            attack += creature.attack();
        }

        // Une taxe sur l'attaque représente grossièrement les coups absorbés par les gardes.
        // Les combats exacts, notamment Ward, Lethal et Percée, sont traités par le simulateur.
        int largestAttack = 0;
        for (CreatureState creature : attacker.board) {
            largestAttack = Math.max(largestAttack, creature.attack());
        }
        for (CreatureState creature : defender.board) {
            if (creature.has(Ability.GUARD)) {
                attack -= Math.max(creature.defense(), (largestAttack + 1) / 2);
                if (creature.has(Ability.WARD)) {
                    attack -= (largestAttack + 1) / 2;
                }
            }
        }
        return Math.max(0, attack);
    }
}
