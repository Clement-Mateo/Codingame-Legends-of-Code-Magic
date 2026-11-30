package locm.model;

/**
 * Créature sur le plateau. L'objet est immuable pour que deux branches puissent le partager.
 * Chaque statistique est la valeur courante, modifiée par les échanges et les objets.
 */
public record CreatureState(int id, int attack, int defense, int abilities, boolean summoned, boolean attacked,
                            int cost) {
    public CreatureState(int id, int attack, int defense, int abilities, boolean summoned, boolean attacked) {
        this(id, attack, defense, abilities, summoned, attacked, -1);
    }
    public boolean has(Ability ability) {
        return ability.in(abilities);
    }

    // Une Charge donnée par un objet peut rendre une créature fraîchement invoquée disponible.
    public boolean ready() {
        return !attacked && (!summoned || has(Ability.CHARGE));
    }

    public CreatureState withStats(int newAttack, int newDefense, int newAbilities) {
        return new CreatureState(id, newAttack, newDefense, newAbilities, summoned, attacked, cost);
    }

    public CreatureState afterAttack() {
        return new CreatureState(id, attack, defense, abilities, summoned, true, cost);
    }

    public CreatureState refreshed() {
        return new CreatureState(id, attack, defense, abilities, false, false, cost);
    }
}
