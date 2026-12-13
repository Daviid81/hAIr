package es.hair.backend.ai.dto;

/** Propuesta pendiente que el cliente debe confirmar antes de reservar o cancelar. */
public record ConfirmacionDto(String id, String tipo, String resumen) {
}
