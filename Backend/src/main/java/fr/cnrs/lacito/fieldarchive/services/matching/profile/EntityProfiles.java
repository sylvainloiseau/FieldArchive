package fr.cnrs.lacito.fieldarchive.services.matching.profile;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** The profiles of one data source, by IRI. */
public final class EntityProfiles {

    private final String dataSourceShortName;
    private final Map<String, EntityProfile> profileByIri = new LinkedHashMap<>();

    public EntityProfiles(String dataSourceShortName) {
        this.dataSourceShortName = dataSourceShortName;
    }

    public String dataSourceShortName() {
        return dataSourceShortName;
    }

    public void add(EntityProfile profile) {
        profileByIri.put(profile.iri(), profile);
    }

    public EntityProfile profileOf(String iri) {
        return profileByIri.get(iri);
    }

    public Collection<EntityProfile> allProfiles() {
        return profileByIri.values();
    }

    public int size() {
        return profileByIri.size();
    }
}
