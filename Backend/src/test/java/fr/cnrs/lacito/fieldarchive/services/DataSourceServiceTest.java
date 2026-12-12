package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.CreateInternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Creation and deletion rules of data sources. */
class DataSourceServiceTest extends OpenProjectTestBase {

    @Test
    void aShortNameWithCharactersOutsideTheRuleIsRefusedAtCreation() {
        CreateExternalDataSourceRequest request = new CreateExternalDataSourceRequest();
        request.setShortName("a/b");
        request.setDisplayName("A slash");

        assertThatThrownBy(() -> dataSourceService.createExternalDataSource(request, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("letters, digits");
    }

    @Test
    void aSecondInternalDataSourceIsRefused() {
        assertThatThrownBy(() -> dataSourceService.createInternalDataSource(
                new CreateInternalDataSourceRequest("other_internal", "Other", "")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void anInternalDataSourceCanBeGivenBackToAProjectThatLostIt() {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.remove(DataSourceService.internalDataSourceDescriptor(connection), null, null,
                    SimpleValueFactory.getInstance().createIRI(NamedGraphs.METADATA_GRAPH_IRI));
        }

        dataSourceService.createInternalDataSource(new CreateInternalDataSourceRequest("alpha_internal_again", "Again", ""));

        assertThat(dataSourceService.internalDataSourceShortName()).isEqualTo("alpha_internal_again");
    }

    @Test
    void theInternalDataSourceCannotBeDeleted() {
        assertThatThrownBy(() -> dataSourceService.deleteDataSource("alpha_internal"))
                .isInstanceOf(ConflictException.class);
    }
}
