package io.github.mhnuk2007.finsim;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI metadata for the platform REST API shown in Swagger UI. */
@Configuration
public class OpenApiConfiguration {

  @Bean
  public OpenAPI finSimOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("FinSim API")
                .version("v1")
                .description(
                    "REST API for managing FinSim institutions, networks, and simulation platform resources."));
  }

  /** Documents network creation validation and responses that inference cannot express. */
  @Bean
  public OpenApiCustomizer networkCreationResponses() {
    return openApi -> {
      var path = openApi.getPaths().get("/api/v1/networks");
      if (path == null || path.getPost() == null) {
        return;
      }
      openApi.getComponents().addSchemas("CreateNetworkRequest", networkCreationRequest());
      Schema<Object> network = new Schema<>();
      network.set$ref("#/components/schemas/Network");
      Schema<Object> error = new Schema<>();
      error.setType("object");
      error.addProperty("code", new StringSchema());
      error.addProperty("message", new StringSchema());
      error.setRequired(List.of("code", "message"));
      path.getPost()
          .setResponses(
              new ApiResponses()
                  .addApiResponse("201", response("Network created.", network))
                  .addApiResponse(
                      "200", response("Matching definition; current network returned.", network))
                  .addApiResponse("400", response("INVALID_INSTITUTION or INVALID_REQUEST.", error))
                  .addApiResponse(
                      "409",
                      response("NETWORK_ALREADY_EXISTS: different name or currencies.", error)));
    };
  }

  private static Schema<?> networkCreationRequest() {
    Schema<Object> request = new Schema<>();
    request.setType("object");
    request.setRequired(List.of("id", "name", "currencies"));
    request.addProperty("id", new StringSchema().pattern("^[a-z0-9][a-z0-9-]{1,62}$"));
    request.addProperty(
        "name",
        new StringSchema()
            .minLength(1)
            .maxLength(100)
            .pattern("\\S")
            .description(
                "Non-blank display name; validated before trimming, then stored trimmed."));
    ArraySchema currencies = new ArraySchema();
    currencies.setMinItems(1);
    currencies.setUniqueItems(false);
    currencies.setItems(new StringSchema().pattern("^[A-Z]{3}$"));
    currencies.setDescription("Currency set; order and duplicate entries are ignored.");
    request.addProperty("currencies", currencies);
    return request;
  }

  private static ApiResponse response(String description, Schema<?> schema) {
    return new ApiResponse()
        .description(description)
        .content(new Content().addMediaType("application/json", new MediaType().schema(schema)));
  }
}
