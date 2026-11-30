package locm.combat.action;

/**
 * Les trois actions partagent le même format interne : une instance source et une cible éventuelle.
 * La cible -1 désigne un héros pour les attaques et objets bleus.
 */
public record Action(ActionType type, int source, int target) {
    public static final int HERO = -1;

    public static Action summon(int id) {
        return new Action(ActionType.SUMMON, id, HERO);
    }

    public static Action use(int id, int target) {
        return new Action(ActionType.USE, id, target);
    }

    public static Action attack(int id, int target) {
        return new Action(ActionType.ATTACK, id, target);
    }
}
