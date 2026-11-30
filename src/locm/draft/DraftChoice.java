package locm.draft;

import java.util.List;

/** Décision et scores dans l'ordre exact envoyé par CodinGame. */
public record DraftChoice(int index, List<DraftScore> scores) {
}
