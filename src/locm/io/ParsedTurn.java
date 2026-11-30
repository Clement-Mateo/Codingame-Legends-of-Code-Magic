package locm.io;

import java.util.List;
import locm.model.CardDefinition;
import locm.model.GameState;

/** Un message réel contient une offre de draft ou une position de combat. */
public record ParsedTurn(List<CardDefinition> offer, GameState battle, List<Integer> enemyPlayed) {
    public boolean isDraft() {
        return battle == null;
    }
}
