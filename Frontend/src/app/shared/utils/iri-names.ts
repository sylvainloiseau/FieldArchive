// The parts of an IRI, as the backend's core/IriNames: the separator is the last '#', else the last '/'.

/** The RiC-O namespace without its trailing '#' (a normalized namespace). */
export const RICO_NORMALIZED_NAMESPACE = 'https://www.ica.org/standards/RiC/ontology';

/** A namespace without its trailing '#' or '/', as the backend's IriNames.withoutTrailingSeparator. */
export function withoutTrailingSeparator(namespace: string): string {
  return namespace.replace(/[#/]$/, '');
}

/** The part of an IRI after its last '#', else after its last '/'; "" for null. */
export function localNameOfIri(iri: string | null | undefined): string {
  if (!iri) return '';
  if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1);
  if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
  return iri;
}
