package locm.combat.search;

import locm.model.GameState;

/** Deux séquences équivalentes pendant le même tour ne doivent occuper qu'une place dans le faisceau. */
record PositionKey(PlayerSnapshot ally, PlayerSnapshot enemy) {
    static PositionKey of(GameState state) {
        return new PositionKey(PlayerSnapshot.of(state.ally()), PlayerSnapshot.of(state.enemy()));
    }
}
