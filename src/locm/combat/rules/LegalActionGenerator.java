package locm.combat.rules;

import java.util.ArrayList;
import java.util.List;
import locm.combat.action.Action;
import locm.model.Ability;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.CardType;
import locm.model.CreatureState;
import locm.model.GameState;
import locm.model.PlayerState;

/** Génère les actions permises par l'état courant, y compris les actions à coût exact ou nul. */
public final class LegalActionGenerator {
    public List<Action> generate(GameState state) {
        List<Action> actions = new ArrayList<>();
        if (state.winner() >= 0) {
            return actions;
        }
        PlayerState actor = state.actor();
        PlayerState defender = state.defender();
        boolean guarded = hasGuard(defender);

        // Les gardes limitent les attaques. Les objets rouges et bleus gardent leurs cibles normales.
        for (CreatureState creature : actor.board) {
            if (!creature.ready()) {
                continue;
            }
            if (!guarded) {
                actions.add(Action.attack(creature.id(), Action.HERO));
            }
            for (CreatureState target : defender.board) {
                if (!guarded || target.has(Ability.GUARD)) {
                    actions.add(Action.attack(creature.id(), target.id()));
                }
            }
        }
        for (CardInstance instance : actor.hand) {
            CardDefinition card = instance.definition();
            if (card.cost() > actor.mana) {
                continue;
            }
            if (card.type() == CardType.CREATURE) {
                if (actor.board.size() < PlayerState.BOARD_LIMIT) {
                    actions.add(Action.summon(instance.id()));
                }
            } else {
                PlayerState targets = card.type() == CardType.GREEN ? actor : defender;
                for (CreatureState target : targets.board) {
                    actions.add(Action.use(instance.id(), target.id()));
                }
                if (card.type() == CardType.BLUE) {
                    actions.add(Action.use(instance.id(), Action.HERO));
                }
            }
        }
        return actions;
    }

    public boolean hasGuard(PlayerState player) {
        for (CreatureState creature : player.board) {
            if (creature.has(Ability.GUARD)) {
                return true;
            }
        }
        return false;
    }
}
