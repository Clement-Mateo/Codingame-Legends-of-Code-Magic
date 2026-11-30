package locm.combat.rules;

import locm.combat.action.Action;
import locm.model.Ability;
import locm.model.CreatureState;
import locm.model.GameState;

/** Résout une attaque à partir des deux créatures avant l'échange, puis applique les deux résultats. */
public final class AttackResolver {
    private final HealthRules healthRules = new HealthRules();

    public void apply(GameState state, Action action) {
        CreatureState attacker = state.actor().creature(action.source());
        if (action.target() == Action.HERO) {
            state.actor().updateCreature(attacker.afterAttack());
            if (attacker.has(Ability.DRAIN)) {
                healthRules.change(state.actor(), attacker.attack());
            }
            healthRules.change(state.defender(), -attacker.attack());
            return;
        }

        // Calculer les deux dégâts avant de retirer une créature évite de perdre sa riposte.
        // Ward absorbe le premier dégât non nul, ce qui bloque également Lethal, Drain et Percée.
        CreatureState defender = state.defender().creature(action.target());
        int outgoing = defender.has(Ability.WARD) ? 0 : attacker.attack();
        int incoming = attacker.has(Ability.WARD) ? 0 : defender.attack();
        CreatureState attacked = takeDamage(defender, attacker, outgoing);
        CreatureState countered = takeDamage(attacker.afterAttack(), defender, incoming);
        state.defender().updateCreature(attacked);
        state.actor().updateCreature(countered);

        if (outgoing > 0 && attacker.has(Ability.DRAIN)) {
            healthRules.change(state.actor(), attacker.attack());
        }
        if (outgoing > defender.defense() && attacker.has(Ability.BREAKTHROUGH)) {
            healthRules.change(state.defender(), defender.defense() - outgoing);
        }
    }

    private CreatureState takeDamage(CreatureState target, CreatureState source, int damage) {
        int abilities = target.abilities();
        if (source.attack() > 0) {
            abilities = Ability.WARD.removeFrom(abilities);
        }
        int defense = damage > 0 && source.has(Ability.LETHAL) ? 0 : target.defense() - damage;
        return target.withStats(target.attack(), defense, abilities);
    }
}
