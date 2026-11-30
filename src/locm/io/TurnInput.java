package locm.io;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.InputStreamReader;
import java.io.IOException;
import java.util.StringTokenizer;

/** Lecteur tamponné : garde le parsing rapide même pendant les premiers tours de la JVM. */
public final class TurnInput {
    private final BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
    private StringTokenizer tokens = new StringTokenizer("");

    /** Une fin de flux avant le tour est normale. Une fin de flux pendant sa lecture est une erreur. */
    public boolean startTurn() throws IOException {
        String line = reader.readLine();
        if (line == null) {
            return false;
        }
        tokens = new StringTokenizer(line);
        return true;
    }

    public int nextInt() throws IOException {
        return Integer.parseInt(next());
    }

    public String next() throws IOException {
        while (!tokens.hasMoreTokens()) {
            tokens = new StringTokenizer(readLine());
        }
        return tokens.nextToken();
    }

    public String readLine() throws IOException {
        String line = reader.readLine();
        if (line == null) {
            throw new EOFException("Tour CodinGame incomplet");
        }
        return line;
    }
}
