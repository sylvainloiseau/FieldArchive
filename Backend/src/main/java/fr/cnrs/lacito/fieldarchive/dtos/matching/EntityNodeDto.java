package fr.cnrs.lacito.fieldarchive.dtos.matching;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.ArrayList;
import java.util.List;

/** An IRI as it appears in one data source, with a snapshot of its label and types. */
public class EntityNodeDto {
    @JsonAlias("dataSource")
    public String dataSourceShortName;
    public String iri;
    public String label;
    @JsonAlias("types")
    public List<String> typeIris = new ArrayList<>();

    public EntityNodeDto() {}

    public EntityNodeDto(String dataSourceShortName, String iri) {
        this.dataSourceShortName = dataSourceShortName;
        this.iri = iri;
    }
}
