import { PrefixDeclaration } from '../../models/sparql.model';
import {
  declaredPrefixesIn, detectedSparqlOperationOf, hasLimitClause, missingPrefixDeclarationsOf, sparqlTextWithCompactIris, sparqlTextWithLimit,
  sparqlTextWithPrefixDeclarations, usedPrefixesIn
} from './sparql-texts';

describe('sparql-texts', () => {
  const rico: PrefixDeclaration = { prefix: 'rico', namespaceIri: 'https://www.ica.org/standards/RiC/ontology#', isUsedInProject: true };
  const owl: PrefixDeclaration = { prefix: 'owl', namespaceIri: 'http://www.w3.org/2002/07/owl#', isUsedInProject: false };
  const rdfs: PrefixDeclaration = { prefix: 'rdfs', namespaceIri: 'http://www.w3.org/2000/01/rdf-schema#', isUsedInProject: true };

  it('tells the declared and the used prefixes, not those in IRIs, strings or comments', () => {
    const sparqlText = 'PREFIX rico: <https://www.ica.org/standards/RiC/ontology#>\n'
      + 'SELECT * WHERE { ?s a rico:Person ; owl:sameAs <http://x.org/a> ; rdfs:label "foaf:name" } # skos:Concept';
    expect(declaredPrefixesIn(sparqlText)).toEqual(['rico']);
    expect(usedPrefixesIn(sparqlText).sort()).toEqual(['owl', 'rdfs', 'rico']);
    expect(missingPrefixDeclarationsOf(sparqlText, [rico, owl, rdfs]).map(declaration => declaration.prefix)).toEqual(['owl', 'rdfs']);
  });

  it('adds the PREFIX lines after the existing ones, once', () => {
    const sparqlText = 'PREFIX rico: <https://www.ica.org/standards/RiC/ontology#>\nSELECT * WHERE { ?s owl:sameAs ?o }';
    expect(sparqlTextWithPrefixDeclarations(sparqlText, [rico, owl])).toBe(
      'PREFIX rico: <https://www.ica.org/standards/RiC/ontology#>\nPREFIX owl: <http://www.w3.org/2002/07/owl#>\nSELECT * WHERE { ?s owl:sameAs ?o }');
  });

  it('appends a LIMIT only when there is none', () => {
    expect(hasLimitClause('SELECT * WHERE { ?s ?p ?o } LIMIT 5')).toBeTrue();
    expect(sparqlTextWithLimit('SELECT * WHERE { ?s ?p ?o }', 100)).toBe('SELECT * WHERE { ?s ?p ?o }\nLIMIT 100\n');
    expect(sparqlTextWithLimit('SELECT * WHERE { ?s ?p ?o } LIMIT 5', 100)).toBe('SELECT * WHERE { ?s ?p ?o } LIMIT 5');
  });

  it('writes the known IRIs as CURIEs and declares their prefixes', () => {
    expect(sparqlTextWithCompactIris('SELECT * WHERE { ?s a <https://www.ica.org/standards/RiC/ontology#Person> ; <http://x.org/p> ?o }', [rico, owl]))
      .toBe('PREFIX rico: <https://www.ica.org/standards/RiC/ontology#>\nSELECT * WHERE { ?s a rico:Person ; <http://x.org/p> ?o }');
  });

  it('detects the operation after the prologue', () => {
    expect(detectedSparqlOperationOf('PREFIX rico: <https://x#>\n# INSERT\nSELECT ?s WHERE {}')).toBe('SELECT');
    expect(detectedSparqlOperationOf('PREFIX rico: <https://x#>\nINSERT DATA { }')).toBe('UPDATE');
    expect(detectedSparqlOperationOf('PREFIX a: <https://a#> PREFIX b: <https://b#> INSERT DATA { }')).toBe('UPDATE');
    expect(detectedSparqlOperationOf('DELETE WHERE { ?s ?p ?o }')).toBe('UPDATE');
    expect(detectedSparqlOperationOf('ASK {}')).toBeNull();
  });
});
