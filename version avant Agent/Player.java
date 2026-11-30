import java.util.ArrayList;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.StringTokenizer;

class Player {

    private static final class TurnInput {
        private final BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        private StringTokenizer tokens = new StringTokenizer("");

        boolean startTurn() throws IOException {
            String line = reader.readLine();
            if (line == null) {
                return false;
            }
            tokens = new StringTokenizer(line);
            return true;
        }

        String next() throws IOException {
            while (!tokens.hasMoreTokens()) {
                String line = reader.readLine();
                if (line == null) {
                    throw new java.io.EOFException("Incomplete turn");
                }
                tokens = new StringTokenizer(line);
            }
            return tokens.nextToken();
        }

        int nextInt() throws IOException {
            return Integer.parseInt(next());
        }

        void skipLine() throws IOException {
            if (reader.readLine() == null) {
                throw new java.io.EOFException("Missing opponent action");
            }
        }
    }

    // inputs
    static ArrayList<Integer> playerHealth = new ArrayList<>();
    static ArrayList<Integer> playerMana = new ArrayList<>();
    static ArrayList<Integer> playerDeck = new ArrayList<>();
    static ArrayList<Integer> playerRune = new ArrayList<>();
    static ArrayList<Integer> playerDraw = new ArrayList<>();

    static int opponentHand;
    static int opponentActions;
    static int cardCount;

    static ArrayList<Card> cards = new ArrayList<>();

    // FOR ME
    static int manaRestant;
    final static int TARGET_PLAYER = -1; // cibler l'adversaire

    static ArrayList<Card> myHand; // liste des cartes dans ma main
    static ArrayList<Card> monstersHand; // liste des monstres dans ma main
    static ArrayList<Card> canInvoque; // liste des monstres que l'on peut invoquer

    static ArrayList<Card> greenObjects; // liste des objets verts (pour boost un monstre)
    static ArrayList<Card> redObjects; // liste des objets rouges (pour tuer un monstre)
    static ArrayList<Card> blueObjects; // liste des objets bleus (pour taper l'adversaire)

    static ArrayList<Card> myBoard; // liste des monstres dans mon board
    static int canAttackSum = 0;

    static ArrayList<Card> ennemyBoard; // liste des monstres dans le board ennemie
    static int ennemyBoardAttackSum = 0;

    static ArrayList<Card> monstersPick; // liste des monstres dans la phase de pick
    static ArrayList<Integer> monstersPickID; // liste des picks correspondant a ces monstres

    static ArrayList<Integer> greenObjectsPickID;
    static ArrayList<Integer> redObjectsPickID;
    static ArrayList<Integer> blueObjectsPickID;

    static String sentActions = ""; // les actions que l'on envoi a la fin du tour

    static boolean perfect = false;
    static boolean ok = false;

    public static void main(String args[]) throws IOException {
        TurnInput in = new TurnInput();

        // game loop
        while (in.startTurn()) {

            Initialise(in);

            // DEBUG

            // System.err.println("playerHand.size() : " + playerHand.size());
            // System.err.println("monstersHand.size() : " + monstersHand.size());
            // System.err.println("canInvoque.size() : " + canInvoque.size());

            // for (int i=0; i < playerHand.size(); i++) {
            // System.err.println("carte " + i + " dans la main :"
            // + "\nId instance : " + playerHand.get(i).instanceId
            // + "\ncost : " + playerHand.get(i).cost
            // + "\nscore : " + playerHand.get(i).battleScore);
            // }

            // for (int i=0; i < myBoard.size(); i++) {
            // System.err.println("carte " + i + " dans mon board :\nId instance : "
            // + myBoard.get(i).instanceId);
            // }

            // for (int i=0; i < ennemyBoard.size(); i++) {
            // System.err.println("carte " + i + " dans le board ennemi :\nId instance : "
            // + ennemyBoard.get(i).instanceId);
            // }

            // #TODO systÃ¨me de scoring pour l'attaque des monstres
            // #TODO probleme ne voit pas les combinaisons de i+1 cartes parfois

            /*****************************************
             **************** ACTION *****************
             ****************************************/

            // PICK PHASE
            if (playerMana.get(0) == 0) {
                bestPick();
            } else {

                /******************************
                 ******** BATTLE PHASE ********
                 ******************************/

                if(myBoard.size() == 6) { // si mon board est plein
                    attackWithAll(); // je fait attaquer tous mes monstres #TODO peut mieux faire
                }

                ennemyBoardAttackSum = 0;
                for (int j = 0; j < ennemyBoard.size(); j++) { // pour chaque monstre du board ennemi
                    ennemyBoardAttackSum += ennemyBoard.get(j).attack; // on calcule la somme de l'attaque de tous ses monstres
                }
                if (ennemyBoardAttackSum >= playerHealth.get(0) - 10) { // si l'adversaire peut me tuer ou s'il en est proche

                    summonBestCombinaisonAndSpellsWhenCritick();

                } else { // sinon j'invoque la meilleure combinaison de monstres et d'objets possible
                    summonBestCombinaisonAndSpells();
                }

                attackWithAll(); // pour si on invoque des charges
                pass(); // puis je termine mon tour
            }

            System.out.println(sentActions);

        }
    }

    public static Card getCard(int id) {
        for (int i = 0; i < cards.size(); i++) {
            if (cards.get(i).cardNumber == id) { // si l'id correspond
                return cards.get(i); // on renvoie la carte correspondante
            }
        }
        return null; // si l'id ne correspond Ã  aucune carte, on renvoie null
    }

    public static void pick(int pick) {
        sentActions += "PICK " + pick;
    }

    public static void pass() {
        sentActions += "PASS";
    }

    public static void attackPlayerWithAll() {
        if (!myBoard.isEmpty()) {
            for (int i = 0; i < myBoard.size(); i++) {
                if (myBoard.get(i).canAttack == true) {
                    myBoard.get(i).attackPlayer();
                }
            }
        }
    }

    public static void use(Card objet, Card target) {
        for (int i = 0; i < myHand.size(); i++) {
            if (objet.cardNumber == myHand.get(i).cardNumber) {
                myHand.remove(i); // on supprime ce monstre de notre main
            }
        }
        sentActions += "USE " + objet.instanceId + " " + target.instanceId + "; ";
    }

    public static void useOnPlayer(Card objet) {
        for (int i = 0; i < myHand.size(); i++) {
            if (objet.cardNumber == myHand.get(i).cardNumber) {
                myHand.remove(i); // on supprime ce monstre de notre main
            }
        }
        sentActions += "USE " + objet.instanceId + " " + TARGET_PLAYER + "; ";
    }

    public static void bestPick() {
        int pick = 0;

        if (monstersPick.isEmpty()) { // s'il n'y a aucun monstre
            if (greenObjects.isEmpty()) { // s'il n'y a pas d'objets verts
                if (redObjects.isEmpty()) { // s'il n'y a pas d'objets rouges
                    if (!blueObjects.isEmpty()) { // s'il y a des objets bleus
                        pick = blueObjectsPickID.get(0); // on recupere le premier objet bleu
                        for (int i = 0; i < blueObjects.size(); i++) { // pour chaque objet bleu
                            if ((blueObjects.get(i)).pickScore > blueObjects.get(pick).pickScore) { // si son score est plus grand que l'objet choisi
                                pick = blueObjectsPickID.get(i); // on renvoi sa clÃ©
                            }
                        }
                    }
                } else { // s'il y a des objets rouges
                    if (blueObjects.isEmpty()) { // s'il n'y a pas d'objets bleus
                        pick = redObjectsPickID.get(0); // on recupere le premier objet rouge
                        for (int i = 0; i < redObjects.size(); i++) { // pour chaque objets rouge
                            if ((redObjects.get(i)).pickScore > redObjects.get(pick).pickScore) { // si son score est plus grand que l'objet choisi
                                pick = redObjectsPickID.get(i); // on renvoi sa clÃ©
                            }
                        }
                    } else { // s'il y a des d'objets bleus
                        Card objetChoisi = redObjects.get(0);
                        pick = redObjectsPickID.get(0); // on recupere le premier objet rouge
                        for (int i = 0; i < redObjects.size(); i++) { // pour chaque objets rouge
                            if ((redObjects.get(i)).pickScore > objetChoisi.pickScore) { // si son score est plus grand que l'objet choisi
                                pick = redObjectsPickID.get(i); // on renvoi sa clÃ©
                                objetChoisi = redObjects.get(i); // on choisi cette objet
                            }
                        }

                        for (int i = 0; i < blueObjects.size(); i++) { // pour chaque objet bleu
                            if ((blueObjects.get(i)).pickScore > objetChoisi.pickScore) { // si son score est plus grand que l'objet choisi
                                pick = blueObjectsPickID.get(i); // on renvoi sa clÃ©
                                objetChoisi = blueObjects.get(i); // on choisi cette objet
                            }
                        }

                    }
                }
            } else { // s'il y a des objets verts
                Card objetChoisi = greenObjects.get(0);
                pick = greenObjectsPickID.get(0); // on recupere le premier objet vert
                for (int i = 0; i < greenObjects.size(); i++) { // pour chaque objets vert
                    if ((greenObjects.get(i)).pickScore > objetChoisi.pickScore) { // si son score est plus grand
                        pick = greenObjectsPickID.get(i); // on renvoi sa clÃ©
                        objetChoisi = greenObjects.get(i);
                    }
                }
            }
        } else if (monstersPick.size() == 1) { // s'il n'y a qu'un monstre
            pick = monstersPickID.get(0); // on renvoi sa clÃ©
        } else if (monstersPick.size() > 1) { // si il y a plus d'un monstre
            pick = monstersPickID.get(0); // on recupere le premier monstre
            for (int i = 1; i < monstersPick.size(); i++) { // pour chaque autre monstre
                if ((monstersPick.get(i)).pickScore > monstersPick.get(pick).pickScore) { // si son score est plus grand
                    pick = monstersPickID.get(i); // on renvoi sa clÃ©
                }
            }
        }

        pick(pick);
    }

    public static void calculCanAttackSum() {
        // TODO les B qui tapent les G

        canAttackSum = 0;
        for (int i = 0; i < myBoard.size(); i++) { // pour chaque monstre de mon board
            if (myBoard.get(i).canAttack == true) { // si il peut attacker
                canAttackSum += myBoard.get(i).attack; // on ajoute son attaque a la somme de l'attaque de tous mes monstres
            }
        }

        int nbChargesInvoquees = 0;

        // #TODO on peut parfois attaquer avec un monstre pour invoquer une charge derriere
        // #TODO choisir la charge qui a le plus d'attaque en prioritÃ©
        for (int i = 0; i < canInvoque.size(); i++) { // pour chaque monstre que je peux invoquer dans ma main
            if (canInvoque.get(i).abilities.contains("C") // si il a charge
            && myBoard.size() + nbChargesInvoquees < 6) { // et que mon board est pas full
                canAttackSum += canInvoque.get(i).attack; // on ajoute son attaque a la somme de l'attaque de tous mes monstres
                nbChargesInvoquees++;
            }
        }

        for (int j = 0; j < ennemyBoard.size(); j++) { // pour chaque monstre du board ennemi
            if (ennemyBoard.get(j).abilities.contains("G")) { // si c'est un garde
                canAttackSum -= ennemyBoard.get(j).defense;

                if (ennemyBoard.get(j).abilities.contains("W")) { // si il a ward
                    canAttackSum -= ennemyBoard.get(j).defense; // je reduit ma somme d'attaque en fonction
                }
                if (ennemyBoard.get(j).abilities.contains("D")) { // si il a drain de vie
                    canAttackSum -= ennemyBoard.get(j).defense; // je reduit ma somme d'attaque en fonction
                }
                if (ennemyBoard.get(j).abilities.contains("W") && ennemyBoard.get(j).abilities.contains("D")) { // si il a ward et drain de vie (en plus de guard !)
                    canAttackSum -= ennemyBoard.get(j).defense; // je reduit ma somme d'attaque en fonction
                }
            }
        }
    }

    public static boolean haveMonsterWichCanAttack() {
        for (int i = 0; i < myBoard.size(); i++) {
            Card myBoardCurrentCard = myBoard.get(i);

            if (myBoardCurrentCard.attack > 0 // si le monstre a une attaque > 0
                    && myBoardCurrentCard.canAttack) {
                return true;
            }
        }
        return false;
    }

    public static void attackWithAll() {

        loop: while (haveMonsterWichCanAttack()) { // tant qu'il me reste des monstres qui n'ont pas attaquÃ©

            calculCanAttackSum(); // on (re)calcul ma somme d'attaque sur le heros ennemi max

            if (ennemyBoard.isEmpty()) { // si le board de l'adversaire est vide
                attackPlayerWithAll(); // on attaque l'adversaire
            } else { // si le board de l'adversaire n'est pas vide

                ennemyBoardAttackSum = 0;
                for (int j = 0; j < ennemyBoard.size(); j++) { // pour chaque monstre du board ennemi
                    ennemyBoardAttackSum += ennemyBoard.get(j).attack; // on calcule la somme de l'attaque de tous ses monstres
                }

                for (Card myBoardCurrentCard : myBoard) { // pour chaque monstre de mon board

                    if (myBoardCurrentCard.attack > 0 // si le monstre a une attaque > 0
                            && myBoardCurrentCard.canAttack) { // et qu'il peut attaquer

                        if (!ennemyBoard.isEmpty()) { // si le board ennemi n'est pas vide

                            Card provoc = null;
                            for (int y = 0; y < ennemyBoard.size() && provoc == null; y++) { // pour chaque monstre du board ennemi tant qu'on a pas trouvÃ© de provocs
                                if (ennemyBoard.get(y).abilities.contains("G")) { // si il y a une provoc
                                    provoc = ennemyBoard.get(y); // on la rÃ©cupere pour l'attaquer
                                }
                            }

                            if (provoc != null) { // si il y a une provoc
                                betterAttack(provoc); // on l'attaque avec le monstre le plus adaptÃ©
                                continue loop;
                            } else if (canAttackSum >= playerHealth.get(1)) { // si la somme de l'attaque de tous mes monstres me fait gagner
                                myBoardCurrentCard.attackPlayer(); // on attaque l'adversaire
                                continue loop;
                            } else if (!myBoardCurrentCard.abilities.contains("G") // si mon monstre n'est pas un garde
                                    && (ennemyBoardAttackSum >= playerHealth.get(0) - 8 // et si la somme de l'attaque de tous ses monstres est proche de me tuer ou me tue
                                            || myBoard.size() == 6)) { // ou si mon board est plein

                                perfect = false;
                                ok = false;
                                boolean perfect2 = false,
                                        perfect3 = false,
                                        perfect4 = false,
                                        ok2 = false;
                                Card monstreCible = ennemyBoard.get(0);
                                for (int j = 0; j < ennemyBoard.size() && !perfect; j++) { // pour chaque monstre du board ennemi
                                    if (ennemyBoard.get(j).abilities.contains("W")) {
                                        if (myBoardCurrentCard.attack == 1 && myBoardCurrentCard.defense < 3) {
                                            if (perfect) {
                                                if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                    monstreCible = ennemyBoard.get(j);
                                                }
                                            } else {
                                                monstreCible = ennemyBoard.get(j);
                                                perfect = true;
                                            }
                                        }
                                    } else {
                                        if (!perfect && myBoardCurrentCard.abilities.contains("L")
                                                && ennemyBoard.get(j).defense > 5) { // si mon monstre a lethal et que le monstre cible a + de 5 de defense
                                            if (perfect2) {
                                                if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                    monstreCible = ennemyBoard.get(j);
                                                }
                                            } else {
                                                monstreCible = ennemyBoard.get(j);
                                                perfect2 = true;
                                            }
                                        }
                                        if (!perfect && !perfect2
                                                && myBoardCurrentCard.attack == ennemyBoard.get(j).defense) { // on tue un monstre avec juste l'attaque necessaire si possible
                                            if (perfect3) {
                                                if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                    monstreCible = ennemyBoard.get(j);
                                                }
                                            } else {
                                                monstreCible = ennemyBoard.get(j);
                                                perfect3 = true;
                                            }
                                        }
                                        if (!perfect && !perfect2 && !perfect3
                                                && myBoardCurrentCard.abilities.contains("B")) { // si le monstre inflige des degats au heros lors de l'attaque d'un monstre
                                            if (myBoardCurrentCard.attack > ennemyBoard.get(j).defense) { // on tue un monstre avec plus d'attaque que necessaire si possible
                                                if (perfect4) {
                                                    if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                        monstreCible = ennemyBoard.get(j);
                                                    }
                                                } else {
                                                    monstreCible = ennemyBoard.get(j);
                                                    perfect4 = true;
                                                }
                                            }
                                        }
                                        if (!perfect && !perfect2 && !perfect3 && !perfect4
                                                && myBoardCurrentCard.attack > ennemyBoard.get(j).defense) { // on tue le monstre avec plus d'attaque que necessaire si possible
                                            if (myBoardCurrentCard.defense > ennemyBoard.get(j).attack
                                                    && !ennemyBoard.get(j).abilities.contains("L")) { // et mon monstre survit
                                                if (ok) {
                                                    if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                        monstreCible = ennemyBoard.get(j);
                                                    }
                                                } else {
                                                    monstreCible = ennemyBoard.get(j);
                                                    ok = true;
                                                }
                                            }
                                            if (!ok) { // et mon monstre ne survit pas
                                                if (ok2) {
                                                    if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                        monstreCible = ennemyBoard.get(j);
                                                    }
                                                } else {
                                                    monstreCible = ennemyBoard.get(j);
                                                    ok2 = true;
                                                }
                                            }
                                        }
                                        if (!perfect && !perfect2 && !perfect3 && !perfect4 && !ok && !ok2) { // sinon on attaque simplement le monstre qui a le plus d'attaque
                                            if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                monstreCible = ennemyBoard.get(j);
                                            }
                                        }
                                    }
                                }
                                myBoardCurrentCard.attack(monstreCible);
                                continue loop;

                            } else { // mon board est pas full, il n'a pas de provoc, je n'ai pas asser de degats pour os l'adversaire et il est pas pret de m'os non plus
                                perfect = false;
                                ok = false;
                                boolean perfect2 = false,
                                        perfect3 = false,
                                        perfect4 = false;
                                Card monstreCible = null;
                                for (int j = 0; j < ennemyBoard.size() && !perfect; j++) { // pour chaque monstre du board ennemi
                                    if (ennemyBoard.get(j).abilities.contains("W")) {
                                        if (myBoardCurrentCard.attack == 1 && myBoardCurrentCard.defense < 3) {
                                            if (perfect) {
                                                if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                    monstreCible = ennemyBoard.get(j);
                                                }
                                            } else {
                                                monstreCible = ennemyBoard.get(j);
                                                perfect = true;
                                            }
                                        }
                                    } else {
                                        if (!perfect && myBoardCurrentCard.abilities.contains("L")
                                                && ennemyBoard.get(j).defense > 5) { // si mon monstre a lethal et que le monstre cible a + de 5 de defense
                                            if (perfect2) {
                                                if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                    monstreCible = ennemyBoard.get(j);
                                                }
                                            } else {
                                                monstreCible = ennemyBoard.get(j);
                                                perfect2 = true;
                                            }
                                        }
                                        if (!perfect && !perfect2
                                                && myBoardCurrentCard.attack == ennemyBoard.get(j).defense) { // on tue un monstre avec juste l'attaque necessaire si possible
                                            if (perfect3) {
                                                if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                    monstreCible = ennemyBoard.get(j);
                                                }
                                            } else {
                                                monstreCible = ennemyBoard.get(j);
                                                perfect3 = true;
                                            }
                                        }
                                        if (!perfect && !perfect2 && !perfect3
                                                && myBoardCurrentCard.abilities.contains("B")) { // si le monstre inflige des degats au heros lors de l'attaque d'un monstre
                                            if (myBoardCurrentCard.attack > ennemyBoard.get(j).defense) { // on tue un monstre avec plus d'attaque que necessaire si possible
                                                if (perfect4) {
                                                    if (ennemyBoard.get(j).attack > monstreCible.attack) {
                                                        monstreCible = ennemyBoard.get(j);
                                                    }
                                                } else {
                                                    monstreCible = ennemyBoard.get(j);
                                                    perfect4 = true;
                                                }
                                            }
                                        }
                                    }
                                }
                                if (perfect || perfect2 || perfect3 || perfect4) {
                                    myBoardCurrentCard.attack(monstreCible);
                                } else {
                                    myBoardCurrentCard.attackPlayer(); // on attaque l'adversaire
                                }
                                continue loop;
                            }
                        } else {
                            myBoardCurrentCard.attackPlayer(); // on attaque l'adversaire
                            continue loop;
                        }
                    }
                }
            }
        }
    }

    /**
     * Attaque le monstre donnÃ© en argument avec le monstre le plus adaptÃ©
     * Bien vÃ©rifier que la cible ai provoc ou sinon que l'ennemy n'ai pas de provoc !
     * #TODO on peux amÃ©liorer la fonction en ajoutant les cas ou on os pas le monstre (survivre c'est mieux)
     */
    public static void betterAttack(Card ennemyMonster) {

        Card monstreUsed = null;

        loop: for (int i = 0; i < myBoard.size(); i++) {
            monstreUsed = myBoard.get(i);

            if (monstreUsed.attack > 0 // si le monstre a une attaque > 0
                    && monstreUsed.canAttack) { // et qu'il peut attacker
                break loop;
            } else {
                monstreUsed = null;
            }
        }

        int bestScore = -1000;

        if (monstreUsed.abilities.contains("W")) {

            if (monstreUsed.abilities.contains("L")) { // si la cible a letal
                for (int j = 0; j < myBoard.size(); j++) { // pour chaque monstre de mon board
                    if (myBoard.get(j).canAttack) { // si le monstre peut attaquer
                        if (!myBoard.get(j).abilities.contains("L")) { // si le monstre n'est pas un letal
                            if (myBoard.get(j).attack + myBoard.get(j).defense < monstreUsed.attack
                                    + monstreUsed.defense) { // on choisi celui qui a les moins grosses stats
                                monstreUsed = myBoard.get(j);
                                bestScore = 5000;
                            }
                        } else {
                            if (monstreUsed.abilities.contains("L") // si le monstre deja choisi est un letal
                                    && myBoard.get(j).attack + myBoard.get(j).defense < monstreUsed.attack
                                            + monstreUsed.defense) { // on choisi celui qui a les moins grosses stats
                                monstreUsed = myBoard.get(j);
                                bestScore = 5000;
                            }
                        }
                    }
                }
            } else {
                for (int j = 0; j < myBoard.size(); j++) { // pour chaque monstre de mon board
                    if (myBoard.get(j).canAttack // si le monstre peut attaquer
                            && myBoard.get(j).attack <= monstreUsed.attack // si l'attaque du monstre est plus petite que celle du monstre choisi
                            && !myBoard.get(j).abilities.contains("L")) { // et que ce n'est pas un letal
                        if (!monstreUsed.abilities.contains("L") // si aucun des 2 monstres n'a letal
                                && myBoard.get(j).attack == monstreUsed.attack) { // et que l'attaque des 2 monstres est la mÃªme
                            if (monstreUsed.defense < monstreUsed.attack && myBoard.get(j).defense > monstreUsed.attack) { // alors on choisi celui qui survit
                                monstreUsed = myBoard.get(j);
                                bestScore = 5000;
                            }
                        } else {
                            monstreUsed = myBoard.get(j);
                            bestScore = 5000;
                        }
                    }
                }
            }
        }

        if (bestScore < 5000 && monstreUsed.abilities.contains("L")) { // si la cible a letal
            for (int j = 0; j < myBoard.size(); j++) { // pour chaque monstre de mon board
                if (myBoard.get(j).canAttack) { // si le monstre peut attaquer

                    if (monstreUsed.defense > 4 && myBoard.get(j).abilities.contains("L")) { // si la cible a 5 hp ou plus et que mon monstre a letal
                        if (monstreUsed.abilities.contains("L")) { // si le monstre choisi avait deja letal
                            if (myBoard.get(j).attack + myBoard.get(j).defense < monstreUsed.attack
                                    + monstreUsed.defense) { // on choisi celui qui a les moins grosses stats
                                monstreUsed = myBoard.get(j);
                                bestScore = 3000;
                            }
                        } else {
                            monstreUsed = myBoard.get(j);
                            bestScore = 3000;
                        }
                    }

                    if (myBoard.get(j).attack >= monstreUsed.defense) { // si le monstre one shot la cible
                        if (myBoard.get(j).attack == monstreUsed.attack) { // si les 2 monstres ont la mÃªme attaque
                            if (myBoard.get(j).defense < monstreUsed.defense) { // on choisi celui qui a la plus petite defense
                                monstreUsed = myBoard.get(j);
                                bestScore = 2500;
                            }
                        } else {
                            monstreUsed = myBoard.get(j);
                            bestScore = 2500;
                        }
                    }
                }
            }

        } else { // si la cible n'a pas letal
            for (int j = 0; j < myBoard.size() && !perfect; j++) { // pour chaque monstre de mon board
                if (myBoard.get(j).canAttack) { // si le monstre peut attacker

                    if (myBoard.get(j).abilities.contains("B")) { // si le monstre inflige des degats au heros lors de l'attaque d'un monstre
                        if (myBoard.get(j).attack > monstreUsed.defense) { // on tue un monstre avec plus d'attaque que necessaire si possible
                            if (myBoard.get(j).defense > monstreUsed.attack) { // si mon monstre survit c'est encore mieux
                                monstreUsed = myBoard.get(j);
                                bestScore = 5000;
                            } else {
                                if (bestScore <= 2500) {
                                    monstreUsed = myBoard.get(j);
                                    bestScore = 2500;
                                }
                            }
                        }
                    }

                    if (myBoard.get(j).abilities.contains("L") && monstreUsed.defense >= 5) { // si mon monstre a letal et que le monstre cible a + de 4 de defense
                        if (myBoard.get(j).defense > monstreUsed.attack) { // si mon monstre survit c'est encore mieux
                            monstreUsed = myBoard.get(j);
                            bestScore = 5000;
                        } else {
                            if (bestScore <= 2500) {
                                monstreUsed = myBoard.get(j);
                                bestScore = 2500;
                            }
                        }
                    }

                    if (bestScore <= 2000 && myBoard.get(j).attack == monstreUsed.defense) { // on tue la provoc avec juste l'attaque necessaire si possible
                        if (myBoard.get(j).defense > monstreUsed.attack) { // si mon monstre survit c'est encore mieux
                            monstreUsed = myBoard.get(j);
                            bestScore = 2000;
                        } else {
                            if (bestScore <= 1500) {
                                monstreUsed = myBoard.get(j);
                                bestScore = 1500;
                            }
                        }
                    }

                    if (bestScore <= 1000 && myBoard.get(j).attack > monstreUsed.defense) { // on tue la provoc avec plus d'attaque que necessaire si possible
                        if (myBoard.get(j).defense > monstreUsed.attack) { // si mon monstre survit c'est encore mieux
                            monstreUsed = myBoard.get(j);
                            bestScore = 1000;
                        } else {
                            if (bestScore <= 500) {
                                monstreUsed = myBoard.get(j);
                                bestScore = 500;
                            }
                        }
                    }
                }
            }
        }
        monstreUsed.attack(ennemyMonster);
    }

    public static void useObjectsAfterCombinaison(int combinaisonCost) {
        // #TODO doublon de la mÃ©thode a supprimer (le doublons est plus rÃ©cent)
        if (combinaisonCost < manaRestant) { // si il me reste du mana en plus je jou des objets si j'en j'ai

            ArrayList<Card> selectedObjects = new ArrayList<>();
            ArrayList<Card> targets = new ArrayList<>();
            int nbObjets = 0;

            if (!myBoard.isEmpty()) { // si mon board n'est pas vide
                if (!greenObjects.isEmpty()) {
                    Card monster0Attack = null;
                    Card monsterLethal = null;
                    Card monsterGarde = null;
                    for (int j = 0; j < myBoard.size(); j++) { // pour chaque monstre de mon board
                        if (myBoard.get(j).attack == 0) { // il y a un monstre a 0 attaque ?
                            monster0Attack = myBoard.get(j);
                        }
                        if (myBoard.get(j).abilities.contains("L")) { // il y a un lethal ?
                            monsterLethal = myBoard.get(j);
                        }
                        if (myBoard.get(j).abilities.contains("G")) { // il y a un lethal ?
                            monsterGarde = myBoard.get(j);
                        }
                    }
                    for (int j = 0; j < greenObjects.size(); j++) { // pour chaque objet vert dans ma main
                        if (combinaisonCost + greenObjects.get(j).cost <= manaRestant) { // si j'ai asser de mana pour l'utiliser
                            manaRestant -= greenObjects.get(j).cost; // on met a jour le mana restant
                            selectedObjects.add(greenObjects.get(j)); // on jou cette objet
                            if (monster0Attack != null && greenObjects.get(j).attack > 0) { // il y a un monstre a 0 attaque et si lo'objet donne de l'attaque
                                targets.add(monster0Attack); // on dÃ©finit le monstre a 0 attaque comme cible
                            } else if (monsterLethal != null && greenObjects.get(j).defense > 0) { // il y a un lethal et si l'objet donne de la defense
                                targets.add(monsterLethal); // on dÃ©finit le monstre lethal comme cible
                            } else {
                                if (monsterGarde != null) {
                                    targets.add(monsterGarde); // on dÃ©finit la cible sur le monstre garde
                                } else {
                                    targets.add(myBoard.get(0)); // on dÃ©finit le premier monstre de mon board comme cible
                                }
                            }
                            nbObjets++;
                        }
                    }
                }
            }

            if (!ennemyBoard.isEmpty()) { // si le board ennemi n'est pas vide
                if (!redObjects.isEmpty()) {
                    for (int j = 0; j < redObjects.size(); j++) { // pour chaque objet rouge dans ma main
                        if (combinaisonCost + redObjects.get(j).cost <= manaRestant) { // si j'ai asser de mana pour l'utiliser
                            manaRestant -= redObjects.get(j).cost; // on met a jour le mana restant
                            selectedObjects.add(redObjects.get(j)); // on jou cette objet
                            perfect = false;
                            ok = false;
                            for (int i = 0; i < ennemyBoard.size(); i++) { // pour chaque monstre du board ennemi
                                if (-redObjects.get(j).defense == ennemyBoard.get(i).defense) { // si l'attaque tue exactement le monstre
                                    perfect = true;
                                    targets.add(ennemyBoard.get(i)); // on dÃ©finit le monstre ennemi en question comme cible
                                }
                                if (!perfect // si on a pas encore trouvÃ© de perfect
                                        && -redObjects.get(j).defense == ennemyBoard.get(i).defense) { // si l'attaque tue le monstre avec du surplus
                                    ok = true;
                                    targets.add(ennemyBoard.get(i)); // on dÃ©finit le monstre ennemi en question comme cible
                                }
                                if (!perfect && !ok) { // si on a pas de trouver de perfect ou de ok
                                    targets.add(ennemyBoard.get(i)); // on dÃ©finit le monstre ennemi en question comme cible
                                }
                            }
                            nbObjets++;
                        }
                    }
                }
            }

            if (!blueObjects.isEmpty()) {
                for (int j = 0; j < blueObjects.size(); j++) { // pour chaque objet bleu dans ma main
                    if (combinaisonCost + blueObjects.get(j).cost <= manaRestant) { // si j'ai asser de mana pour l'utiliser
                        manaRestant -= blueObjects.get(j).cost; // on met a jour le mana restant
                        useOnPlayer(blueObjects.get(j)); // on jou cet objet sur l'adversaire
                        nbObjets++;
                    }
                }
            }

            for (int i = 0; i < selectedObjects.size(); i++) { // pour chaque objet choisi
                use(selectedObjects.get(i), targets.get(i)); // je l'utilise sur la cible associÃ©e
            }
        }
    }

    /**
     * Invocation lorsque l'etat n'est pas critique
     */
    private static void summonBestCombinaisonAndSpells() {

        // #TODO gÃ©rer les cartes Ã  0 mana de maniÃ¨re spÃ©ciale

        calculCanAttackSum(); // on calcul la somme de mon attaque
        if (canAttackSum >= playerHealth.get(1)) { // si j'ai asser d'attaque pour le tuer
            for (int i = 0; i < canInvoque.size(); i++) {
                if (canInvoque.get(i).abilities.contains("C")) {
                    canInvoque.get(i).summon();
                }
            }
        } else {
            ArrayList<Integer> bestScore = new ArrayList<>(); // chaque Ã©lÃ©ment i correspond au score de la combinaison au meilleur score pour i cartes
            ArrayList<ArrayList<Card>> cardCombinaisons = new ArrayList<ArrayList<Card>>(); // chaque Ã©lÃ©ment i correspond a la combinaison au meilleur score pour i cartes

            boolean haveCombinaison = true;
            for (int i = 1; i < canInvoque.size() + 1 // pour chaque combinaison de i cartes (max le nombre de monstres que je peux jouer)
                    && haveCombinaison; i++) { // tant qu'il y a des combinaisons
                cardCombinaisons.add(new ArrayList<Card>()); // on crÃ©er la liste qui contiendra la combinaison de cette taille de meilleure score
                int combinaisonCost = 0;
                int combinaisonScore = 0;
                for (int y = 0; y < canInvoque.size(); y++) { // pour chaque monstre que je peux jouer dans ma main
                    if (cardCombinaisons.get(i - 1).size() == 0) { // si la combinaison est vide
                        combinaisonCost = 0; // on reinitialise le cout de la combinaison
                        combinaisonScore = 0; // on reinitialise le score de la combinaison
                    }
                    Card monster = canInvoque.get(y);
                    if (cardCombinaisons.get(i - 1).size() < i) { // si la combinaison ne fait pas encore la bonne taille
                        if ((combinaisonCost + monster.cost) <= manaRestant) { // et qu'on a assez de mana pour y ajouter cette carte
                            cardCombinaisons.get(i - 1).add(monster); // on ajoute la carte a la combinaison
                            combinaisonCost += monster.cost; // on met a jour le cout de la combinaison
                            combinaisonScore += monster.battleScore; // on met a jour le score de la combinaison
                        }
                    } else { // si la combinaison fait deja la bonne taille
                        for (int j = 0; j < cardCombinaisons.get(i - 1).size(); j++) { // pour chaque carte de la combinaison
                            if (combinaisonCost + monster.cost <= manaRestant) { // si le cout total de la carte plus le reste de la combinaison ne depasse pas mon mana
                                if (monster.battleScore >= cardCombinaisons.get(i - 1).get(j).battleScore) { // et que son score est egal ou plus grand
                                    cardCombinaisons.get(i - 1).set(j, monster); // on modifie la combinaison
                                    combinaisonScore += monster.battleScore
                                            - cardCombinaisons.get(i - 1).get(j).battleScore; // on modifie le score de la combinaison
                                    combinaisonCost += monster.cost; // on modifie le cout de la combinaison
                                }
                            }
                        }
                    }
                    if (y == canInvoque.size() - 1 && cardCombinaisons.get(i - 1).size() < i) { // si on arrive a la fin de la main et que la combinaison n'atteind pas la bonne taille
                        cardCombinaisons.remove(i - 1); // on supprime cette combinaison
                        haveCombinaison = false; // et on arrete de chercher des combinaisons
                    }
                }

                if (haveCombinaison) {
                    bestScore.add(combinaisonScore); // on crÃ©er un nouveau meilleur score pour les combinaisons de cette taille
                    System.err.println("combinaison de " + i + " cartes : ");
                    System.err.println("score : " + combinaisonScore);
                    System.err.println("cost : " + combinaisonCost);
                    for(Card monstre : cardCombinaisons.get(i-1)) {
                        System.err.println("id: " + monstre.instanceId);
                    }
                }
            }

            if (!bestScore.isEmpty()) { // s'il y a au moins une combinaison possible

                int maxScore = -1000;
                int combinaisonNum = 0;

                for (int i = 0; i < bestScore.size(); i++) { // pour chaque combinaison
                    if (bestScore.get(i) > maxScore) { // si son score est plus grand que le meilleur score actuel
                        maxScore = bestScore.get(i); // on met a jour le meilleure score
                        combinaisonNum = i; // on choisi d'invoquer cette combinaison
                    }
                }

                int combinaisonCost = 0;
                System.err.println("cardCombinaisons.size() : " + cardCombinaisons.size());
                System.err.println("combinaisonNum : " + combinaisonNum);
                for (int i = 0; i < cardCombinaisons.get(combinaisonNum).size(); i++) { // pour chaque monstre de la meilleure combinaison
                    combinaisonCost += cardCombinaisons.get(combinaisonNum).get(i).cost; // j'ajoute son cout pour calculer le cout total de ma combinaison
                    cardCombinaisons.get(combinaisonNum).get(i).summon(); // je l'invoque
                }

                manaRestant -= combinaisonCost;
                useObjectsAfterCombinaison(combinaisonCost);

            } else { // s'il n'y a pas de combinaisons possibles

                ArrayList<Card> selectedObjects = new ArrayList<>();
                ArrayList<Card> targets = new ArrayList<>();
                int nbObjets = 0;

                /** bon moment pour utiliser un objet vert ? **/
                if (!myBoard.isEmpty()) { // si mon board n'est pas vide
                    if (!greenObjects.isEmpty()) {
                        Card monster0Attack = null;
                        Card monsterLethal = null;
                        Card monsterWithBigLifeAndSmallAttack = null;
                        Card monsterGarde = null;
                        for (int j = 0; j < myBoard.size(); j++) { // pour chaque monstre de mon board
                            if (myBoard.get(j).attack == 0) { // il y a un monstre a 0 attaque ?
                                monster0Attack = myBoard.get(j);
                            }
                            if (myBoard.get(j).abilities.contains("L")) { // il y a un lethal ?
                                monsterLethal = myBoard.get(j);
                            }
                            if (myBoard.get(j).attack <= 3 && myBoard.get(j).defense > 5) { // il y a un monstre avec peu d'attaque mais beaucoup de vie
                                monsterWithBigLifeAndSmallAttack = myBoard.get(j);
                            }
                            if (myBoard.get(j).abilities.contains("G")) { // il y a un guard ?
                                monsterGarde = myBoard.get(j);
                            }
                        }
                        for (int j = 0; j < greenObjects.size(); j++) { // pour chaque objet vert dans ma main
                            if (greenObjects.get(j).cost < manaRestant) { // si j'ai asser de mana pour l'utiliser
                                manaRestant -= greenObjects.get(j).cost; // on met a jour le mana restant
                                selectedObjects.add(greenObjects.get(j)); // on jou cette objet
                                if (monster0Attack != null && greenObjects.get(j).attack > 0) { // il y a un monstre a 0 attaque et si l'objet donne de l'attaque
                                    targets.add(monster0Attack); // on dÃ©finit le monstre a 0 attaque comme cible
                                } else if (monsterLethal != null && greenObjects.get(j).defense > 0) { // il y a un lethal et si l'objet donne de la defense
                                    targets.add(monsterLethal); // on dÃ©finit le monstre lethal comme cible
                                } else if (monsterWithBigLifeAndSmallAttack != null && greenObjects.get(j).attack > 0) { // il y a un monstre avec peu d'attaque et beaucoup de vie et l'objet donne de l'attaque
                                    targets.add(monsterWithBigLifeAndSmallAttack); // on dÃ©finit la cible sur le monstre avec peu d'attaque et beaucoup de vie
                                } else if (monsterGarde != null) {
                                    targets.add(monsterGarde); // on dÃ©finit la cible sur le monstre garde
                                } else {
                                    targets.add(myBoard.get(0)); // on dÃ©finit le premier monstre de mon board comme cible
                                }
                                nbObjets++;
                            }
                        }
                    }
                }

                /** bon moment pour utiliser un objet rouge ? **/
                if (!ennemyBoard.isEmpty()) { // si le board ennemi n'est pas vide
                    if (!redObjects.isEmpty()) {
                        for (int j = 0; j < redObjects.size(); j++) { // pour chaque objet rouge dans ma main
                            if (redObjects.get(j).cost < manaRestant) { // si j'ai asser de mana pour l'utiliser
                                manaRestant -= redObjects.get(j).cost; // on met a jour le mana restant
                                selectedObjects.add(redObjects.get(j)); // on jou cette objet
                                perfect = false;
                                ok = false;
                                for (int i = 0; i < ennemyBoard.size(); i++) { // pour chaque monstre du board ennemi
                                    if (-redObjects.get(j).defense == ennemyBoard.get(i).defense) { // si l'attaque tue exactement le monstre
                                        perfect = true;
                                        targets.add(ennemyBoard.get(i)); // on dÃ©finit le monstre ennemi en question comme cible
                                    }
                                    if (!perfect // si on a pas encore trouvÃ© de perfect
                                            && -redObjects.get(j).defense == ennemyBoard.get(i).defense) { // si l'attaque tue le monstre avec du surplus
                                        ok = true;
                                        targets.add(ennemyBoard.get(i)); // on dÃ©finit le monstre ennemi en question comme cible
                                    }
                                    if (!perfect && !ok) { // si on a pas de trouver de perfect ou de ok
                                        targets.add(ennemyBoard.get(i)); // on dÃ©finit le monstre ennemi en question comme cible
                                    }
                                }
                                nbObjets++;
                            }
                        }
                    }
                }

                /** bon moment pour utiliser un objet bleu ? **/
                if (!blueObjects.isEmpty()) {
                    for (int j = 0; j < blueObjects.size(); j++) { // pour chaque objet bleu dans ma main
                        if (blueObjects.get(j).cost < manaRestant) { // si j'ai asser de mana pour l'utiliser
                            manaRestant -= blueObjects.get(j).cost; // on met a jour le mana restant
                            useOnPlayer(blueObjects.get(j)); // on jou cet objet sur l'adversaire
                        }
                    }
                }

                /** j'utilise les objets selectionnnÃ©s **/
                for (int i = 0; i < selectedObjects.size(); i++) { // pour chaque objet choisi
                    use(selectedObjects.get(i), targets.get(i)); // je l'utilise sur la cible associÃ©e
                }
            }
        }
    }

    /**
     * Invocation lorsque l'etat est critique
     */
    private static void summonBestCombinaisonAndSpellsWhenCritick() {

        calculCanAttackSum(); // on calcul la somme de mon attaque
        if (canAttackSum >= playerHealth.get(1)) { // si j'ai asser d'attaque pour le tuer
            for (int i = 0; i < canInvoque.size(); i++) {
                if (canInvoque.get(i).abilities.contains("C") && myBoard.size() < 6) { // attention a la limite de board #TODO faire une methode invoqueBestCharges()
                    canInvoque.get(i).summon();
                }
            }
        } else {
            ArrayList<Card> combinaison = new ArrayList<Card>();
            int combinaisonCost = 0;
            boolean garde = false;

            /* 1ere vague pour les gardes */
            for (int i = 0; i < canInvoque.size(); i++) { // pour chaque monstre de ma main que je peux invoquer
                Card monster = canInvoque.get(i);
                if (monster.abilities.contains("G")) { // si c'est un garde
                    if (monster.cost + combinaisonCost <= manaRestant) { // s'il me reste asser de mana
                        combinaisonCost += monster.cost; // je met a jour le coup de ma combinaison
                        combinaison.add(monster); // je choisi ce monstre
                        garde = true;
                    } else {
                        ok = false;
                        for (int y = 0; y < combinaison.size() && !ok; y++) { // pour chaque monstre de ma combinaison
                            if (monster.cost <= combinaison.get(y).cost) { // si le monstre de ma main coute autant ou moins cher que le monstre de ma combinaison
                                if (monster.battleScore > combinaison.get(y).battleScore) { // et que son score est plus grand
                                    combinaisonCost += monster.cost - combinaison.get(y).cost; // je met a jour le coup de ma combinaison
                                    combinaison.set(y, monster); // je choisi ce monstre
                                    ok = true;
                                }
                            }
                        }
                    }
                }
            }
            if (garde) {
                /* 2Ã¨me vague pour ajouter les non gardes */
                for (int i = 0; i < canInvoque.size(); i++) { // pour chaque monstre de ma main que je peux invoquer
                    Card monster = canInvoque.get(i);
                    if (monster.cost + combinaisonCost <= manaRestant) { // s'il me reste asser de mana
                        combinaisonCost += monster.cost; // je met a jour le cout de ma combinaison
                        combinaison.add(monster); // je choisi ce monstre
                    } else {
                        ok = false;
                        for (int y = 0; y < combinaison.size() && !ok; y++) { // pour chaque monstre de ma combinaison
                            if (!combinaison.get(y).abilities.contains("G")) { // si ce n'est pas un garde
                                if (monster.cost <= combinaison.get(y).cost) { // si le monstre de ma main coute autant ou moins cher que le monstre de ma combinaison
                                    if (monster.battleScore > combinaison.get(y).battleScore
                                            || monster.abilities.contains("D")) { // et que son score est plus grand ou qu'il a ddv
                                        combinaisonCost += monster.cost - combinaison.get(y).cost; // je met a jour le coup de ma combinaison
                                        combinaison.set(y, monster); // je choisi ce monstre
                                        ok = true;
                                    }
                                }
                            }
                        }
                    }
                }

                manaRestant -= combinaisonCost;
                for (int i = 0; i < combinaison.size(); i++) { // pour chaque monstre de la combinaison
                    combinaison.get(i).summon(); // je l'invoque
                }

                /* on ajoute des objets si possible */
                useObjectsAfterCombinaison(combinaisonCost);
            } else { // si on a pas de garde alors on jou de maniÃ¨re habituelle
                summonBestCombinaisonAndSpells();
            }
        }
    }

    public static void Initialise(TurnInput in) throws IOException {

        for (int i = 0; i < 2; i++) {
            if (playerHealth.size() < 2) {
                playerHealth.add(in.nextInt());
                playerMana.add(in.nextInt());
                playerDeck.add(in.nextInt());
                playerRune.add(in.nextInt());
                playerDraw.add(in.nextInt());
            } else {
                playerHealth.set(i, in.nextInt());
                playerMana.set(i, in.nextInt());
                playerDeck.set(i, in.nextInt());
                playerRune.set(i, in.nextInt());
                playerDraw.set(i, in.nextInt());
            }
        }

        opponentHand = in.nextInt();
        opponentActions = in.nextInt();
        for (int i = 0; i < opponentActions; i++) {
            in.skipLine();
        }

        cardCount = in.nextInt();
        manaRestant = playerMana.get(0);
        sentActions = "";

        cards = new ArrayList<>();

        // PICK PHASE
        monstersPick = new ArrayList<Card>();
        monstersPickID = new ArrayList<Integer>();

        greenObjectsPickID = new ArrayList<Integer>();
        redObjectsPickID = new ArrayList<Integer>();
        blueObjectsPickID = new ArrayList<Integer>();

        // BATTLE PHASE
        myHand = new ArrayList<Card>();

        monstersHand = new ArrayList<Card>();
        canInvoque = new ArrayList<Card>();

        // OBJETS
        greenObjects = new ArrayList<Card>();
        redObjects = new ArrayList<Card>();
        blueObjects = new ArrayList<Card>();

        // ON BOARD
        myBoard = new ArrayList<Card>();
        ennemyBoard = new ArrayList<Card>();

        for (int i = 0; i < cardCount; i++) {

            cards.add(new Card());
            Card card = cards.get(i);

            card.cardNumber = in.nextInt();
            card.instanceId = in.nextInt();
            card.location = in.nextInt();
            card.cardType = in.nextInt();
            card.cost = in.nextInt();
            card.attack = in.nextInt();
            card.defense = in.nextInt();
            card.abilities = in.next();
            card.myHealthChange = in.nextInt();
            card.opponentHealthChange = in.nextInt();
            card.cardDraw = in.nextInt();
            card.pickScore = card.calculPickScore();
            card.battleScore = card.calculBattleScore();

            /* PICK PHASE */
            if (card.cardType == 0) { // si c'est un monstre
                monstersPick.add(card);
                monstersPickID.add(i);
            }

            if (card.cardType == 1) { // si c'est un objet vert
                greenObjects.add(card);
                greenObjectsPickID.add(i);
            }

            if (card.cardType == 2) { // si c'est un objet rouge
                redObjects.add(card);
                redObjectsPickID.add(i);
            }

            if (card.cardType == 3) { // si c'est un objet bleu
                blueObjects.add(card);
                blueObjectsPickID.add(i);
            }

            /* BATTLE PHASE */
            if (card.location == 0) { // si la carte est dans ma main
                myHand.add(card); // je l'ajoute a la liste des cartes dans ma main
                if (card.cardType == 0) { // si c'est un monstre
                    monstersHand.add(card); // je l'ajoute a la liste des monstres dans ma main
                    if (manaRestant >= card.cost) { // si j'ai asser de mana pour l'invoquer
                        canInvoque.add(card); // je l'ajoute a ma liste des monstres que je peux invoquer
                    }
                }
            } else if (card.location == 1) {
                myBoard.add(card);
                card.canAttack = true; // je debloque son attaque
            } else if (card.location == -1) {
                ennemyBoard.add(card);
            }
        }
    }

    /**
     * @param board
     * @param abilities
     * @return true ssi le board donnÃ© en argument contient un monstre qui a TOUTES
     *         les abilitÃ©s donnÃ©es en argument
     */
    public static boolean boardContainsAbility(ArrayList<Card> board, String abilities) {
        for (Card card : board) {
            if (card.abilities.contains(abilities)) {
                return true;
            }
        }
        return false;
    }
}

/**
 * Card.java
 * 
 * @author mateo
 *         Tout ce qui concerne les cartes
 */
class Card {
    int cardNumber;
    int instanceId;
    int location;
    int cardType;
    int cost;
    int attack;
    int defense;
    String abilities;
    boolean canAttack; // true ssi le monstre peut attacker
    int myHealthChange;
    int opponentHealthChange;
    int cardDraw;
    double pickScore;
    double battleScore;

    public Card() {
        super();
        this.canAttack = false;
        this.pickScore = 0;
        this.battleScore = 0;
    }

    public Card(int cardNumber, int instanceId, int location, int cardType, int cost, int attack, int defense,
            String abilities, int myHealthChange, int opponentHealthChange, int cardDraw) {
        super();
        this.cardNumber = cardNumber;
        this.instanceId = instanceId;
        this.location = location;
        this.cardType = cardType;
        this.cost = cost;
        this.attack = attack;
        this.defense = defense;
        this.abilities = abilities;
        this.canAttack = false;
        this.myHealthChange = myHealthChange;
        this.opponentHealthChange = opponentHealthChange;
        this.cardDraw = cardDraw;
        this.pickScore = 0;
        this.battleScore = 0;
    }

    public double calculPickScore() {
        if (cardType == 0) { // si c'est un monstre
            pickScore = (attack + defense - cost * 2) * 6 + myHealthChange + opponentHealthChange + cardDraw * 2;
            if (abilities.contains("B")) {
                pickScore += attack * 0.5;
            }
            if (abilities.contains("G")) {
                pickScore += attack * 0.4 + defense * 0.6;
            }
            if (abilities.contains("D")) {
                pickScore += attack * 0.6;
            }
            if (abilities.contains("L")) {
                pickScore += defense * 0.6;
            }
            if (abilities.contains("C")) {
                pickScore += attack * 0.3;
                if (abilities.contains("B") && Player.boardContainsAbility(Player.ennemyBoard, "G")) {
                    pickScore += attack;
                }
                if (abilities.contains("D")) {
                    pickScore += 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
                }
            }
            if (abilities.contains("W")) {
                pickScore += attack * 0.5;
                if (abilities.contains("G")) {
                    pickScore += 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
                }
                if (abilities.contains("L")) {
                    pickScore += 5;
                }
                if (abilities.contains("D")) {
                    pickScore += attack + 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
                }
            }
            // TMP
            if (attack == 0) {
                pickScore -= 30;
            }
        } else { // si c'est un objet
            pickScore = myHealthChange + opponentHealthChange + cardDraw * 2;
            if (cardType == 1) { // si c'est un objet vert
                pickScore += (attack + defense - cost * 2) * 2 - 100; // on prend le meilleur mais on prefere toujours les monstres
            } else if (cardType == 2) { // si c'est un objet rouge
                pickScore += (defense - cost) * 2 - 500; // on prend le meilleur mais on prefere toujours les objets verts
            } else { // si c'est un objet bleu
                pickScore += (defense - cost) * 2 - 499; // alors on prend le meilleur (a peine mieux que les objets rouges)
            }
        }
        return pickScore;
    }

    public double calculBattleScore() {
        if (cardType == 0) { // si c'est un monstre
            battleScore = (attack + defense) * 6;

            if(location == 0) { // si la carte est dans ma main
                battleScore += myHealthChange + opponentHealthChange;
                battleScore += cardDraw * (Player.manaRestant - (Player.myBoard.size() * 2));
            }

            if (abilities.contains("B")) {
                battleScore += attack * 0.5;
            }
            if (abilities.contains("D")) {
                battleScore += attack * 0.6 + 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
            }
            if (abilities.contains("G")) {
                battleScore += attack * 0.3 + defense * 0.6 + 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
            }
            if (abilities.contains("L")) {
                battleScore += 5 + defense * 0.6;
            }
            if (abilities.contains("C")) {
                battleScore += attack * 0.3;
                if (abilities.contains("B") && Player.boardContainsAbility(Player.ennemyBoard, "G")) {
                    battleScore += attack;
                }
                if (abilities.contains("D")) {
                    battleScore += 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
                }
            }
            if (abilities.contains("W")) {
                battleScore += attack * 0.5;
                if (abilities.contains("G")) {
                    battleScore += 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
                }
                if (abilities.contains("L")) {
                    battleScore += 5;
                }
                if (abilities.contains("D")) {
                    battleScore += attack + 30 - (Player.playerHealth.get(0)) * 0.3; // moins on a de vie plus c'est cool
                }
            }
            // TMP
            if (attack == 0) {
                battleScore -= 30;
            }
        } else { // si c'est un objet
            battleScore = myHealthChange + opponentHealthChange;
            if (cardType == 1) { // si c'est un objet vert
                battleScore += (attack + defense - cost * 2) * 2 - 100; // on prend le meilleur mais on prefere toujours les monstres
            }

            if (cardType == 2) { // si c'est un objet rouge
                battleScore += (defense - cost) * 2 - 300; // on prend le meilleur mais on prefere toujours les objets bleu
            }

            if (cardType == 3) { // si c'est un objet bleu
                battleScore += (defense - cost) * 2 - 200; // on prend le meilleur mais on prefere les objets verts
            }
        }
        return battleScore;
    }

    public void summon() {
        for (int i = 0; i < Player.myHand.size(); i++) {
            if (cardNumber == Player.myHand.get(i).cardNumber) {
                Player.myHand.remove(i); // on supprime ce monstre de notre main
            }
        }
        Player.myBoard.add(this);
        if (abilities.contains("C")) {
            Player.myBoard.get(Player.myBoard.size() - 1).canAttack = true;
        } else {
            Player.myBoard.get(Player.myBoard.size() - 1).canAttack = false;
        }
        Player.sentActions += "SUMMON " + instanceId + "; ";
    }

    public void attack(Card target) {

        for (int i = 0; i < Player.myBoard.size(); i++) {
            if (cardNumber == Player.myBoard.get(i).cardNumber) {
                Player.myBoard.get(i).canAttack = false;
                if(target.attack >= defense && !abilities.contains("W")) { // si le monstre meurt en l'attaquant
                    Player.myBoard.remove(i);
                } else {
                    if(!abilities.contains("W")) {
                        abilities.replace("W", "");
                    } else {
                        defense -= target.attack;
                    }
                }
            }
        }
        if ((attack >= target.defense || abilities.contains("L")) && !target.abilities.contains("W")) { // si on tue le monstre
            for (int i = 0; i < Player.ennemyBoard.size(); i++) {
                if (target.cardNumber == Player.ennemyBoard.get(i).cardNumber) {
                    Player.ennemyBoard.remove(i); // on supprime ce monstre du board ennemi
                }
            }
        }

        Player.sentActions += "ATTACK " + instanceId + " " + target.instanceId + "; ";
    }

    public void attackPlayer() {
        for (int i = 0; i < Player.myBoard.size(); i++) {
            if (cardNumber == Player.myBoard.get(i).cardNumber) {
                Player.myBoard.get(i).canAttack = false; // on bloque l'attaque pour ce tour
            }
        }
        Player.sentActions += "ATTACK " + instanceId + " " + Player.TARGET_PLAYER + "; ";
    }

}

class Attaque {
    Card source;
    Card cible;
    int score;

    public Attaque (Card _source, Card _cible) {
        source = _source;
        cible = _cible;

        source.calculBattleScore();
        cible.calculBattleScore();
        
        if(cible.abilities.contains("W")) {
            // cible perd bouclier divin #TODO rÃ©percution sur score
        } else {
            if(source.abilities.contains("L") || source.attack >= cible.defense) { // si la cible meurt
                score += cible.battleScore;
            } else {
                // cible perd vie #TODO rÃ©percution sur score
            }
        }

        if(source.abilities.contains("W")) {
            // source perd bouclier divin #TODO rÃ©percution sur score
        } else {
            if(cible.abilities.contains("L") || cible.attack >= source.defense) { // si la source meurt
                score -= source.battleScore;
            } else {
                // source perd vie #TODO rÃ©percution sur score
            }
        }

        if(source.abilities.contains("B") && !cible.abilities.contains("W")) {
            if(source.attack > cible.defense) {
                score += source.attack - cible.defense;
            }
        }
    }

    /**
     * attaque du heros ennemi
     */
    public Attaque (Card _source) {
        source = _source;
        cible = null;

        score += source.attack;
    }
}