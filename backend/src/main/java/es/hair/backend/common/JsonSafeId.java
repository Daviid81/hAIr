package es.hair.backend.common;

public final class JsonSafeId {

    public static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;

    private JsonSafeId() {
    }

    public static long require(long id) {
        if (id < 1 || id > MAX_SAFE_INTEGER) {
            throw new IllegalStateException("El identificador no se puede representar con precisión en JSON.");
        }
        return id;
    }
}
