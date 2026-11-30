package locm.combat.rules;

import java.util.List;
import locm.model.CardDefinition;
import locm.model.CardInstance;
import locm.model.GameState;
import locm.model.PlayerState;

/** Passe au joueur suivant et traite le mana, les créatures disponibles, les pioches et la fatigue. */
public final class TurnTransition {
    private final HealthRules healthRules = new HealthRules();

    public GameState next(GameState previous, List<CardDefinition> drawSample) {
        GameState next = new GameState(previous.ally().copy(), previous.enemy().copy(),
                1 - previous.active(), previous.ply() + 1);
        PlayerState starting = next.actor();

        // L'arbitre augmente le maximum puis retire éventuellement le bonus d'un mana.
        // L'ordre compte au plafond : un maximum de 13 retombe à 12 si tout le mana a été dépensé.
        starting.maxMana = Math.min(starting.maxMana + 1, starting.bonusMana ? 13 : 12);
        if (starting.bonusMana && starting.mana == 0) {
            starting.bonusMana = false;
            starting.maxMana--;
        }
        starting.mana = starting.maxMana;
        starting.board.replaceAll(creature -> creature.refreshed());

        // Une pioche hypothétique occupe une place réelle. Les identifiants négatifs ne sont
        // utilisés que dans l'arbre simulé et sont distincts de la cible héros (-1).
        int toDraw = starting.nextDraw;
        starting.nextDraw = 1;
        starting.runeDraw = 0;
        for (int i = 0; i < toDraw; i++) {
            if (healthRules.deckExhausted(starting, next.ply())) {
                healthRules.fatigue(starting);
            } else if (starting.handSize() == PlayerState.HAND_LIMIT) {
                break;
            } else {
                starting.deck--;
                if (i < drawSample.size()) {
                    starting.hand.add(new CardInstance(-1000 - next.ply() * 16 - i, drawSample.get(i)));
                } else {
                    starting.hiddenHand++;
                }
            }
        }
        return next;
    }
}
