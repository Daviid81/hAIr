package es.hair.backend.auth;

public record FirebaseIdentity(String uid, String email, String displayName, boolean emailVerified) {
}
