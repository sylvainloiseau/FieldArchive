package fr.cnrs.lacito.fieldarchive.dtos;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class CreateInternalDataSourceRequest {

    private String shortName;     // e.g. "myproject_internal"
    private String displayName;   // e.g. "Main internal source"
    private String description;   // free text
}
