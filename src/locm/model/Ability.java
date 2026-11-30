package locm.model;

/** Un bit par capacité : les copies de plateau restent légères pendant la recherche. */
public enum Ability {
    BREAKTHROUGH('B'), CHARGE('C'), DRAIN('D'), GUARD('G'), LETHAL('L'), WARD('W');

    private final char symbol;
    private final int bit = 1 << ordinal();

    Ability(char symbol) {
        this.symbol = symbol;
    }

    public boolean in(int mask) {
        return (mask & bit) != 0;
    }

    public int removeFrom(int mask) {
        return mask & ~bit;
    }

    public static String format(int mask) {
        StringBuilder text = new StringBuilder(6);
        for (Ability ability : values()) {
            text.append(ability.in(mask) ? ability.symbol : '-');
        }
        return text.toString();
    }

    // Le protocole utilise un tiret quand la capacité est absente.
    public static int parse(String text) {
        int mask = 0;
        for (Ability ability : values()) {
            if (text.indexOf(ability.symbol) >= 0) {
                mask |= ability.bit;
            }
        }
        return mask;
    }
}
