package com.tixora.backend.config;

import java.util.List;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.tixora.backend.exception.ApiError;
import com.tixora.backend.exception.ApiErrorCode;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityScheme;

@Configuration
public class OpenApiConfiguration {
    @Bean
    OpenAPI tixoraApi() {
        return new OpenAPI()
                .info(new Info().title("Tixora API").version("v1"))
                .components(new Components().addSecuritySchemes("bearerAuth",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }

    @Bean
    OpenApiCustomizer eventApiErrors() {
        return api -> {
            ModelConverters.getInstance().read(ApiError.class).forEach(api.getComponents()::addSchemas);
            api.getPaths().forEach((path, item) -> {
                if (!path.startsWith("/api/v1/")) {
                    return;
                }
                item.readOperations().forEach(operation -> {
                    addError(operation, ApiErrorCode.VALIDATION_FAILED);
                    addError(operation, ApiErrorCode.INTERNAL_ERROR);
                    if (path.contains("{eventId}")) {
                        addError(operation, ApiErrorCode.EVENT_NOT_FOUND);
                    }
                    if (path.startsWith("/api/v1/admin/")) {
                        addError(operation, ApiErrorCode.FORBIDDEN);
                        addError(operation, ApiErrorCode.AUTHENTICATION_REQUIRED);
                        operation.getResponses().get("401").getContent().get("application/json")
                                .addExamples("invalidToken", new Example().value(ApiErrorCode.INVALID_ACCESS_TOKEN.body()));
                    } else if (path.startsWith("/api/v1/reservations") || path.equals("/api/v1/me/tickets")) {
                        addError(operation, ApiErrorCode.FORBIDDEN);
                        addError(operation, ApiErrorCode.AUTHENTICATION_REQUIRED);
                        operation.getResponses().get("401").getContent().get("application/json")
                                .addExamples("invalidToken", new Example().value(ApiErrorCode.INVALID_ACCESS_TOKEN.body()));
                        addError(operation, ApiErrorCode.BOOKING_CONTENTION);
                        if (path.contains("{reservationId}")) addError(operation, ApiErrorCode.RESERVATION_NOT_FOUND);
                        if (path.equals("/api/v1/reservations")) {
                            addError(operation, ApiErrorCode.EVENT_NOT_FOUND);
                            addError(operation, ApiErrorCode.EVENT_STARTED);
                            addError(operation, ApiErrorCode.INSUFFICIENT_INVENTORY);
                            addError(operation, ApiErrorCode.TICKET_LIMIT_EXCEEDED);
                        }
                        if (path.endsWith("/cancel")) {
                            addError(operation, ApiErrorCode.RESERVATION_CONFIRMED);
                            addError(operation, ApiErrorCode.RESERVATION_EXPIRED);
                        }
                        if (path.endsWith("/confirm-payment")) {
                            addError(operation, ApiErrorCode.RESERVATION_CANCELLED);
                            addError(operation, ApiErrorCode.RESERVATION_EXPIRED);
                        }
                    } else if (path.startsWith("/api/v1/events")) {
                        operation.setSecurity(List.of());
                    }
                });
                if (item.getPut() != null) {
                    addError(item.getPut(), ApiErrorCode.CAPACITY_BELOW_ALLOCATED);
                    addError(item.getPut(), ApiErrorCode.BOOKING_CONTENTION);
                }
            });
        };
    }

    private static void addError(Operation operation, ApiErrorCode code) {
        var media = new MediaType()
                .schema(new Schema<>().$ref("#/components/schemas/ApiError"))
                .addExamples(code.name(), new Example().value(code.body()));
        operation.getResponses().addApiResponse(Integer.toString(code.status().value()),
                new ApiResponse().description(code.name()).content(new Content().addMediaType("application/json", media)));
    }
}
