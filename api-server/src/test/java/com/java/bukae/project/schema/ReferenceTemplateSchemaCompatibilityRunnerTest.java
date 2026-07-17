package com.java.bukae.project.schema;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceTemplateSchemaCompatibilityRunnerTest {

    @Test
    void disabledPropertyRemovesStartupSchemaMutator() {
        new ApplicationContextRunner()
                .withUserConfiguration(ReferenceTemplateSchemaCompatibilityRunner.class)
                .withPropertyValues("app.schema.reference-template-compatibility.enabled=false")
                .run(context -> assertThat(context)
                        .doesNotHaveBean(ReferenceTemplateSchemaCompatibilityRunner.class));
    }
}
