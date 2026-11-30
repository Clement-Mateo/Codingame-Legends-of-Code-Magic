package locm.combat.rules;

import locm.combat.action.Action;
import locm.combat.action.ActionType;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Applique une action déjà validée. La position fournie en entrée reste disponible pour les autres branches. */
public final class ActionSimulator {
    private final HealthRules healthRules = new HealthRules();
    private final AttackResolver attacks = new AttackResolver();
    private final ItemResolver items = new ItemResolver();

    public GameState apply(GameState before, Action action) {
        GameState after = before.copy();
        if (action.type() == ActionType.ATTACK) {
            attacks.apply(after, action);
            return after;
        }

        PlayerState actor = after.actor();
        CardInstance instance = actor.card(action.source());
        CardDefinition card = instance.definition();
        actor.hand.remove(instance);
        actor.mana -= card.cost();

        // Une carte jouée paie son coût et quitte la main une fois, même en présence de doublons.
        int enemyHealthChange = card.enemyHealth();
        if (action.type() == ActionType.SUMMON) {
            actor.addCreature(new CreatureState(instance.id(), card.attack(), card.defense(),
                    card.abilities(), true, false, card.cost(), card.defense()));
        } else {
            if (action.target() != Action.HERO) {
                items.applyToCreature(after, card, action.target());
            }
            enemyHealthChange = items.enemyHealthChange(card, action.target());
        }
        // Les effets sur les héros et la pioche sont résolus après l'invocation ou le ciblage de l'objet.
        healthRules.change(actor, card.selfHealth());
        healthRules.change(after.defender(), enemyHealthChange);
        actor.nextDraw += card.draw();
        return after;
    }
}
