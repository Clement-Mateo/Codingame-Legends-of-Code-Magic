package locm.model;

/** Exemplaire en main. Deux exemplaires de la même définition ont des identifiants distincts. */
public record CardInstance(int id, CardDefinition definition) {
}
