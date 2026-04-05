package parcauto.service;

import parcauto.model.Entretien;
import parcauto.model.EtatVehicule;
import parcauto.model.Vehicule;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Service central du parc automobile.
 *
 * Couvre les étapes 6 à 10 du parcours :
 *   Étape 6  — List + Map cohérentes
 *   Étape 7  — Set + unicité par immatriculation
 *   Étape 8  — Map<Long, List<Entretien>> multi-niveau
 *   Étapes 9 — Streams : filter / map / sorted / limit
 *   Étape 10 — Streams : stats (average, count, groupingBy)
 */
public class ParcAutoService {

    // =========================================================================
    // ÉTAPE 6 — Stockage dual : List + Map indexée par immatriculation
    //
    // Problème que Map résout que List ne résout pas bien :
    //   • List.contains() ou une recherche par immat imposent un parcours
    //     linéaire O(n) — coûteux sur un grand parc.
    //   • Map donne un accès O(1) en moyenne via la clé (hash).
    //   • La List conserve l'ordre d'insertion et permet l'iteration ordonnée ;
    //     les deux structures sont complémentaires.
    // =========================================================================

    /** Source de vérité ordonnée */
    private final List<Vehicule>          vehicules          = new ArrayList<>();

    /** Index rapide immatriculation → Vehicule */
    private final Map<String, Vehicule>   indexParImmat      = new HashMap<>();

    // =========================================================================
    // ÉTAPE 8 — Map<Long, List<Entretien>> : données liées multi-niveau
    // =========================================================================

    /** Un véhicule peut avoir 0..N entretiens */
    private final Map<Long, List<Entretien>> entretiensParVehiculeId = new HashMap<>();

    // =========================================================================
    // ÉTAPE 6 — Insertion / suppression avec cohérence List + Map
    // =========================================================================

    /**
     * Ajoute un véhicule.
     * Maintient la cohérence List ↔ Map en une seule opération atomique.
     *
     * @throws IllegalArgumentException si l'immatriculation existe déjà
     */
    public void ajouterVehicule(Vehicule v) {
        Objects.requireNonNull(v, "Vehicule ne peut pas être null");
        String immat = normaliser(v.getImmatriculation());

        if (indexParImmat.containsKey(immat)) {
            throw new IllegalArgumentException(
                    "Immatriculation déjà présente : " + v.getImmatriculation());
        }

        vehicules.add(v);               // ajout en queue de liste
        indexParImmat.put(immat, v);    // indexation simultanée
    }

    /**
     * Supprime un véhicule par immatriculation.
     * Retire de la List ET de la Map pour rester cohérent.
     *
     * @return le véhicule supprimé, ou empty si absent
     */
    public Optional<Vehicule> supprimerVehicule(String immat) {
        String cle = normaliser(immat);
        Vehicule v = indexParImmat.remove(cle);  // O(1)
        if (v != null) {
            vehicules.remove(v);                 // O(n) acceptable sur List
            entretiensParVehiculeId.remove(v.getId()); // nettoyage entretiens liés
        }
        return Optional.ofNullable(v);
    }

    /**
     * Recherche un véhicule par immatriculation — O(1) grâce à la Map.
     */
    public Optional<Vehicule> rechercher(String immat) {
        return Optional.ofNullable(indexParImmat.get(normaliser(immat)));
    }

    // =========================================================================
    // ÉTAPE 7 — Set + unicité (equals/hashCode basés sur immatriculation)
    //
    // Pourquoi HashSet dépend de hashCode autant que de equals ?
    //   HashSet stocke les éléments dans des « buckets » déterminés par
    //   hashCode(). Lors d'un add(), Java :
    //     1. Calcule hashCode() → trouve le bucket.
    //     2. Dans ce bucket, appelle equals() pour vérifier l'unicité.
    //   Si hashCode() n'est pas overridé, deux objets "égaux" (même immat)
    //   peuvent tomber dans des buckets différents → equals() n'est jamais
    //   appelé → le doublon passe ! Le contrat fondamental exige :
    //     a.equals(b)  ⟹  a.hashCode() == b.hashCode()
    // =========================================================================

    /**
     * Retourne un Set dédupliqué des véhicules.
     * Grâce à equals/hashCode sur immatriculation, deux objets avec la même
     * immat comptent comme un seul.
     */
    public Set<Vehicule> vehiculesUniques() {
        return new HashSet<>(vehicules);
    }

    // =========================================================================
    // ÉTAPE 8 — Entretiens : Map<Long, List<Entretien>>
    //
    // Pourquoi retourner une liste vide plutôt que null ?
    //   • null force l'appelant à tester != null avant chaque usage
    //     → code verbeux, risque de NullPointerException oublié.
    //   • Une liste vide est une valeur valide et exploitable directement
    //     (size() == 0, stream().forEach(...) ne fait rien, etc.).
    //   • C'est le principe « Null Object Pattern » : préférer un objet neutre.
    // =========================================================================

    /**
     * Enregistre un entretien.
     * computeIfAbsent crée la liste seulement si elle n'existe pas encore.
     */
    public void ajouterEntretien(Entretien e) {
        Objects.requireNonNull(e, "Entretien null");
        entretiensParVehiculeId
                .computeIfAbsent(e.getVehiculeId(), id -> new ArrayList<>())
                .add(e);
    }

    /**
     * Retourne les entretiens d'un véhicule — jamais null, liste vide si aucun.
     */
    public List<Entretien> getEntretiens(Long vehiculeId) {
        return entretiensParVehiculeId.getOrDefault(vehiculeId, Collections.emptyList());
    }

    // =========================================================================
    // ÉTAPE 9 — Streams (1) : filter / map / sorted / limit
    //
    // Intérêt du pipeline  source → opérations → résultat :
    //   • Lisibilité : chaque étape exprime une intention (filter = sélection,
    //     map = transformation, sorted = tri) sans variable intermédiaire.
    //   • Lazy evaluation : les opérations intermédiaires ne s'exécutent qu'au
    //     moment de l'opération terminale (collect, findFirst…) → pas de calcul
    //     inutile.
    //   • Compositionnalité : on peut ajouter/retirer une étape sans réécrire
    //     la logique adjacente.
    // =========================================================================

    /** Véhicules disponibles (filter) */
    public List<Vehicule> vehiculesDisponibles() {
        return vehicules.stream()
                .filter(v -> v.getEtat() == EtatVehicule.DISPONIBLE)
                .collect(Collectors.toList());
    }

    /** Immatriculations triées alphabétiquement (map + sorted) */
    public List<String> immatriculationsTriees() {
        return vehicules.stream()
                .map(Vehicule::getImmatriculation)
                .sorted()
                .collect(Collectors.toList());
    }

    /** Les 3 véhicules avec le plus grand kilométrage (sorted desc + limit) */
    public List<Vehicule> top3Kilometrage() {
        return vehicules.stream()
                .sorted(Comparator.comparingInt(Vehicule::getKilometrage).reversed())
                .limit(3)
                .collect(Collectors.toList());
    }

    // =========================================================================
    // ÉTAPE 10 — Streams (2) : stats (average, count, groupingBy)
    //
    // Pourquoi groupingBy est plus lisible qu'une Map construite à la main ?
    //   Version manuelle :
    //     Map<EtatVehicule, Long> map = new HashMap<>();
    //     for (Vehicule v : vehicules) {
    //         map.merge(v.getEtat(), 1L, Long::sum);
    //     }
    //   Version Stream :
    //     vehicules.stream().collect(groupingBy(Vehicule::getEtat, counting()))
    //   → Une seule ligne déclarative, sans état mutable explicite,
    //     facile à modifier (changer counting() par summingInt(...), etc.).
    // =========================================================================

    /** Kilométrage moyen de la flotte */
    public OptionalDouble kilometrageMoyen() {
        return vehicules.stream()
                .mapToInt(Vehicule::getKilometrage)
                .average();
    }

    /** Nombre de véhicules par état */
    public Map<EtatVehicule, Long> nombreParEtat() {
        return vehicules.stream()
                .collect(Collectors.groupingBy(
                        Vehicule::getEtat,
                        Collectors.counting()
                ));
    }

    /**
     * Total des coûts d'entretien par véhicule (id → somme en €).
     * Utilise la Map d'entretiens déjà construite.
     */
    public Map<Long, Integer> coutTotalEntretiensParVehicule() {
        return entretiensParVehiculeId.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        e -> e.getValue().stream()
                                .mapToInt(Entretien::getCoutEuros)
                                .sum()
                ));
    }

    // =========================================================================
    // Utilitaires
    // =========================================================================

    /** Normalise une immatriculation pour les comparaisons (insensible à la casse) */
    private static String normaliser(String immat) {
        return immat == null ? null : immat.trim().toUpperCase();
    }

    /** Accesseur en lecture seule sur la liste complète */
    public List<Vehicule> getTousLesVehicules() {
        return Collections.unmodifiableList(vehicules);
    }
}
