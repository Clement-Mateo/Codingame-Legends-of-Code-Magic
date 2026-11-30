package locm.combat.evaluation;

import java.util.Arrays;
import locm.model.Ability;
import locm.model.CreatureState;
import locm.model.PlayerState;

/** Indices de plateau et dégâts maximum du prochain tour sans utiliser de carte en main. */
public final class ThreatEvaluator {
    public int guardValue(CreatureState guard, PlayerState side, PlayerState opponent) {
        int pressure = totalAttack(opponent);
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
        int danger = Math.max(0, pressure + 5 - side.health);
        return Math.min(guard.defense() + (guard.has(Ability.WARD) ? 2 : 0), danger + protectedValue);
    }

    public int boardThreat(PlayerState side, PlayerState opponent) {
        int threat = 0;
        boolean guarded = opponent.hasGuard();
        for (CreatureState creature : side.board) {
            int attack = creature.attack();
            threat += 3 * attack + (attack > 0 ? 3 : 0);
            if (attack > 0 && creature.has(Ability.LETHAL)) {
                threat += 9;
            }
            threat += attackAbilityValue(creature, side, opponent, guarded, false, true);
            if (creature.has(Ability.GUARD)) {
                threat += 3;
            }
        }
        return threat;
    }

    int attackAbilityValue(CreatureState attacker, PlayerState side, PlayerState opponent, boolean guarded,
                           boolean opponentActsFirst, boolean recurringDrain) {
        int attack = attacker.attack();
        int healing = attacker.has(Ability.DRAIN) ? Math.min(attack, Math.max(0, 30 - side.health)) : 0;
        if (attacker.has(Ability.DRAIN) && attack > 0) {
            if (attack >= 2) {
                // Pour nos créatures, un point d'attaque Drain vaut deux points de défense (3 chacun).
                int durability = Math.min(5, attacker.defense()) + (attacker.has(Ability.WARD) ? 2 : 0);
                healing += recurringDrain ? Math.min(4, 1 + attack / 2)
                        : 6 * attack + Math.max(0, attack - 4) * durability;
            }
            if (healing > 0 && opponentActsFirst && easyKnockout(attacker, side, opponent, false)) {
                healing /= 4;
            }
        }
        boolean breakthrough = attacker.has(Ability.BREAKTHROUGH);
        if (attack == 0 || (healing == 0 && !breakthrough)) {
            return 0;
        }

        int best = guarded ? 0 : healing;
        for (CreatureState target : opponent.board) {
            if ((guarded && !target.has(Ability.GUARD)) || target.has(Ability.WARD)) {
                continue;
            }
            int excess = breakthrough ? Math.max(0, attack - target.defense()) : 0;
            if (!recurringDrain) {
                excess += excess * Math.max(0, attack - 4) / 2;
            }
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

    boolean easyKnockout(CreatureState attacker, PlayerState side, PlayerState opponent, boolean smallOnly) {
        if (side.hasGuard() && !attacker.has(Ability.GUARD)) {
            return false;
        }
        int hits = 0;
        int damage = 0;
        int smallest = Integer.MAX_VALUE;
        int lethalHits = 0;
        for (CreatureState threat : opponent.board) {
            if (threat.attack() > 0 && (!smallOnly || (threat.attack() <= 2 && threat.defense() <= 2))) {
                hits++;
                damage += threat.attack();
                smallest = Math.min(smallest, threat.attack());
                lethalHits += threat.has(Ability.LETHAL) ? 1 : 0;
            }
        }
        if (smallOnly && hits < 2) {
            return false;
        }
        if (attacker.has(Ability.WARD)) {
            return hits >= 2 && (lethalHits > 0 || damage - smallest >= attacker.defense());
        }
        return lethalHits > 0 || damage >= attacker.defense();
    }

    public int nextAttack(PlayerState attacker, PlayerState defender) {
        if (!defender.hasGuard()) {
            return totalAttack(attacker);
        }
        int[] power = new int[attacker.board.size()];
        int count = 0;
        int lethal = 0;
        int pierce = 0;
        for (CreatureState creature : attacker.board) {
            if (creature.attack() > 0) {
                power[count] = creature.attack();
                lethal |= creature.has(Ability.LETHAL) ? 1 << count : 0;
                pierce |= creature.has(Ability.BREAKTHROUGH) ? 1 << count : 0;
                count++;
            }
        }
        if (count == 0) {
            return 0;
        }

        int size = 1 << count;
        int[] sums = new int[size];
        for (int mask = 1; mask < size; mask++) {
            sums[mask] = sums[mask & (mask - 1)] + power[Integer.numberOfTrailingZeros(mask)];
        }
        int[] cleared = new int[size];
        int[] blocked = new int[size];
        int[] nextCleared = new int[size];
        int[] nextBlocked = new int[size];
        int[] knockouts = new int[size];
        Arrays.fill(cleared, -1);
        Arrays.fill(blocked, -1);
        cleared[0] = 0;

        // Attribuer un sous-ensemble disjoint d'attaques à chaque garde. La riposte ne change
        // pas les dégâts possibles au héros, puisque chaque créature ne frappe qu'une fois.
        int all = size - 1;
        for (CreatureState guard : defender.board) {
            if (!guard.has(Ability.GUARD)) {
                continue;
            }
            fillKnockouts(guard, lethal, pierce, sums, knockouts);
            Arrays.fill(nextCleared, -1);
            Arrays.fill(nextBlocked, -1);
            for (int used = 0; used < size; used++) {
                int already = Math.max(cleared[used], blocked[used]);
                if (already < 0) {
                    continue;
                }
                nextBlocked[used] = Math.max(nextBlocked[used], already);
                int free = all ^ used;
                for (int hits = free; hits > 0; hits = (hits - 1) & free) {
                    int excess = knockouts[hits];
                    if (excess < 0) {
                        continue;
                    }
                    int spent = used | hits;
                    if (cleared[used] >= 0) {
                        nextCleared[spent] = Math.max(nextCleared[spent], cleared[used] + excess);
                    }
                    if (blocked[used] >= 0) {
                        nextBlocked[spent] = Math.max(nextBlocked[spent], blocked[used] + excess);
                    }
                }
            }
            int[] swap = cleared;
            cleared = nextCleared;
            nextCleared = swap;
            swap = blocked;
            blocked = nextBlocked;
            nextBlocked = swap;
        }

        int best = 0;
        for (int used = 0; used < size; used++) {
            best = Math.max(best, blocked[used]);
            if (cleared[used] >= 0) {
                best = Math.max(best, cleared[used] + sums[all ^ used]);
            }
        }
        return best;
    }

    private void fillKnockouts(CreatureState guard, int lethal, int pierce, int[] sums, int[] knockouts) {
        Arrays.fill(knockouts, -1);
        int defense = guard.defense();
        boolean ward = guard.has(Ability.WARD);
        for (int hits = 1; hits < sums.length; hits++) {
            for (int finishing = hits; finishing != 0; finishing &= finishing - 1) {
                int last = Integer.lowestOneBit(finishing);
                int earlier = hits ^ last;
                if (ward) {
                    for (int absorbed = earlier; absorbed != 0; absorbed &= absorbed - 1) {
                        int shieldHit = Integer.lowestOneBit(absorbed);
                        int damaging = earlier ^ shieldHit;
                        knockouts[hits] = Math.max(knockouts[hits],
                                finishingDamage(damaging, last, defense, lethal, pierce, sums));
                    }
                } else {
                    knockouts[hits] = Math.max(knockouts[hits],
                            finishingDamage(earlier, last, defense, lethal, pierce, sums));
                }
            }
        }
    }

    private int finishingDamage(int earlier, int last, int defense, int lethal, int pierce, int[] sums) {
        // Les coups précédents doivent laisser le garde vivant. Ward absorbe le premier coup séparément.
        if ((earlier & lethal) != 0 || sums[earlier] >= defense) {
            return -1;
        }
        int difference = sums[earlier | last] - defense;
        if (difference < 0 && (last & lethal) == 0) {
            return -1;
        }
        return (last & pierce) != 0 ? Math.max(0, difference) : 0;
    }

    int totalAttack(PlayerState attacker) {
        int attack = 0;
        for (CreatureState creature : attacker.board) {
            attack += creature.attack();
        }
        return attack;
    }
}
