/** Namespace → short label, edited in the ontology labels dialog (frontend-only state). */
export type OntologyLabels = Record<string, string>;

export let DEFAULT_ONTOLOGY_LABELS: OntologyLabels = {
  "https://www.ica.org/standards/RiC/ontology#": "rico",
  "http://uspn.fr/app#": "Application",
  "http://www.w3.org/2002/07/owl#": "OWL",
  "http://www.w3.org/2000/01/rdf-schema#": "RDFS",
  "http://purl.org/dc/terms/": "Dublin Core",
  "https://schema.org/": "schema",
  "http://purl.org/dc/elements/1.1/" : "dc"
};
