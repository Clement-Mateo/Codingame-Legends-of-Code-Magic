package locm.combat.rules;

import locm.combat.action.Action;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Applique les capacités avant les statistiques, dans le même ordre que l'arbitre. */
public final class ItemResolver {
    public void applyToCreature(GameState state, CardDefinition item, int id) {
        boolean friendly = item.type() == CardType.GREEN;
        PlayerState owner = friendly ? state.actor() : state.defender();
        CreatureState target = owner.creature(id);

        // Un objet qui retire Ward et inflige des dégâts peut donc toucher sa cible immédiatement.
        // Si Ward reste présent, il absorbe la baisse de défense, mais la baisse d'attaque s'applique.
        int abilities = friendly ? target.abilities() | item.abilities() : target.abilities() & ~item.abilities();
        int defense = target.defense();
        if (item.defense() < 0 && Ability.WARD.in(abilities)) {
            abilities = Ability.WARD.removeFrom(abilities);
        } else {
            defense += item.defense();
        }
        owner.updateCreature(target.withStats(Math.max(0, target.attack() + item.attack()), defense, abilities));
    }

    public int enemyHealthChange(CardDefinition item, int target) {
        // Sur le héros, un objet bleu convertit son modificateur de défense en changement de PV.
        return item.enemyHealth() + (target == Action.HERO ? item.defense() : 0);
    }
}
