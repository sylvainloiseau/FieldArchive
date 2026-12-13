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

/** The namespace of an IRI with its separator (`http://x/a#`), as the backend's IriNames.namespaceWithSeparatorOf; "" when it has none. */
export function namespaceWithSeparatorOf(iri: string): string {
  const separatorIndex = iri.includes('#') ? iri.lastIndexOf('#') : iri.lastIndexOf('/');
  return iri.substring(0, separatorIndex + 1);
}

/**
 * True when the IRI's own namespace is the given namespace key (with or without its trailing
 * separator). Stricter than a prefix test: `…/ontologyExtension#X` is not in `…/ontology`.
 */
export function isIriInNamespace(iri: string, namespaceKey: string): boolean {
  return withoutTrailingSeparator(namespaceWithSeparatorOf(iri)) === withoutTrailingSeparator(namespaceKey);
}
