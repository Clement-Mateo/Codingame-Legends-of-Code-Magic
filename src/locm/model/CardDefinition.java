package locm.model;

/** Carte du catalogue. Un changement de PV négatif représente une perte pour le joueur concerné. */
public record CardDefinition(int number, CardType type, int cost, int attack, int defense,
                             int abilities, int selfHealth, int enemyHealth, int draw) {
    public boolean has(Ability ability) {
        return ability.in(abilities);
    }
}
