package fr.cnrs.lacito.fieldarchive.dtos;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class CreateInternalDataSourceRequest {

    private String shortName;     // ex: "myproject_internal"
    private String displayName;   // ex: "Source interne principale"
    private String description;   // texte libre
}
