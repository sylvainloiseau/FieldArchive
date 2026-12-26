// CURIEs (prefix:localName) of the matching configuration: expansion and compaction.

/**
 * The standard prefixes, usable in CURIEs even when the configuration does not declare them.
 * The same map as the backend's RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX: keep both in step.
 */
export const STANDARD_NAMESPACE_BY_PREFIX: Record<string, string> = {
  rdf: 'http://www.w3.org/1999/02/22-rdf-syntax-ns#',
  rdfs: 'http://www.w3.org/2000/01/rdf-schema#',
  owl: 'http://www.w3.org/2002/07/owl#',
  xsd: 'http://www.w3.org/2001/XMLSchema#',
  dcterms: 'http://purl.org/dc/terms/',
  dc: 'http://purl.org/dc/elements/1.1/',
  dcmitype: 'http://purl.org/dc/dcmitype/',
  skos: 'http://www.w3.org/2004/02/skos/core#',
  foaf: 'http://xmlns.com/foaf/0.1/',
  rico: 'https://www.ica.org/standards/RiC/ontology#',
  premis: 'http://www.loc.gov/premis/rdf/v3/',
  relSubType: 'http://id.loc.gov/vocabulary/preservation/relationshipSubType/'
};

export function isAbsoluteIri(iriOrCurie: string): boolean {
  return iriOrCurie.includes('://') || iriOrCurie.startsWith('urn:');
}

export function expandCurie(iriOrCurie: string, namespaceByPrefix: Record<string, string>): string {
  const trimmedIriOrCurie = iriOrCurie.trim();
  if (isAbsoluteIri(trimmedIriOrCurie)) return trimmedIriOrCurie;
  const colonIndex = trimmedIriOrCurie.indexOf(':');
  if (colonIndex <= 0) return trimmedIriOrCurie;
  const prefix = trimmedIriOrCurie.substring(0, colonIndex);
  const namespace = namespaceByPrefix[prefix] ?? STANDARD_NAMESPACE_BY_PREFIX[prefix];
  return namespace ? namespace + trimmedIriOrCurie.substring(colonIndex + 1) : trimmedIriOrCurie;
}

export function compactIri(iri: string, namespaceByPrefix: Record<string, string>): string {
  let longestMatchingPrefixAndNamespace: [string, string] | null = null;
  for (const [prefix, namespace] of Object.entries({ ...STANDARD_NAMESPACE_BY_PREFIX, ...namespaceByPrefix })) {
    if (namespace && iri.startsWith(namespace)
        && (!longestMatchingPrefixAndNamespace || namespace.length > longestMatchingPrefixAndNamespace[1].length)) {
      const localName = iri.substring(namespace.length);
      if (localName && !localName.includes('/') && !localName.includes('#')) longestMatchingPrefixAndNamespace = [prefix, namespace];
    }
  }
  return longestMatchingPrefixAndNamespace
    ? `${longestMatchingPrefixAndNamespace[0]}:${iri.substring(longestMatchingPrefixAndNamespace[1].length)}`
    : iri;
}
