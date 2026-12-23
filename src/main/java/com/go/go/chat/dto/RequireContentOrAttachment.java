package com.go.go.chat.dto;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.UUID;

/**
 * Requires {@code content} to be non-blank unless at least one {@code attachmentIds} entry is provided,
 * binding any violation directly to the {@code content} property for consistent {@code details.content} errors.
 */
@Documented
@Constraint(validatedBy = RequireContentOrAttachment.Validator.class)
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireContentOrAttachment {

    String message() default "content must not be blank when no attachments are provided";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    interface ContentOrAttachmentAware {
        String content();

        List<UUID> attachmentIds();

        default String contentHtml() {
            return null;
        }

        default boolean hasGif() {
            return false;
        }
    }

    class Validator implements ConstraintValidator<RequireContentOrAttachment, ContentOrAttachmentAware> {

        @Override
        public boolean isValid(ContentOrAttachmentAware value, ConstraintValidatorContext context) {
            if (value == null) {
                return true;
            }
            boolean hasText = value.content() != null && !value.content().isBlank();
            boolean hasHtml = value.contentHtml() != null && !value.contentHtml().isBlank();
            boolean hasAttachments = value.attachmentIds() != null && !value.attachmentIds().isEmpty();
            if (hasText || hasHtml || hasAttachments || value.hasGif()) {
                return true;
            }
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
                    .addPropertyNode("content")
                    .addConstraintViolation();
            return false;
        }
    }
}
