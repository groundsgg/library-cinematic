package gg.grounds.cinematic.validation

/** Stable identifiers for localized diagnostics. Persist names, never ordinals. */
public enum class SceneError {
    /** Invalid JSON or a value outside the document schema. */
    MALFORMED,
    /** No reader exists for the declared scene version. */
    UNSUPPORTED_VERSION,
    /** Invalid asset identifier or mismatch with the requested ID. */
    INVALID_ID,
    /** Repeated path, actor or object key. */
    DUPLICATE_ID,
    /** A local reference cannot be resolved. */
    UNKNOWN_REFERENCE,
    /** Invalid duration, order or placement on the timeline. */
    INVALID_TIME,
    /** A numeric token exceeds the finite double range. */
    NON_FINITE,
    /** Encoded document exceeds the byte limit. */
    TOO_LARGE,
    /** A required feature or resource is unavailable on this host. */
    MISSING_CAPABILITY,
    /** A symbolic link or special file prevents safe access. */
    UNSAFE_FILE,
    /** The requested scene does not exist. */
    NOT_FOUND,
    /** The filesystem could not complete the operation. */
    IO_ERROR,
}

/**
 * First diagnostic in validation order.
 *
 * @property code Machine-readable category.
 * @property path JSON field path starting at $. Array indices are zero-based. File errors use $.
 */
public data class SceneProblem(val code: SceneError, val path: String)

/**
 * Carries a structured diagnostic across scene decoders.
 *
 * @property problem Machine-readable error and path of the first invalid field.
 */
public class SceneFault internal constructor(public val problem: SceneProblem, message: String) :
    IllegalArgumentException(message)

@JvmSynthetic
/** Stop validation at the first failing field. */
public fun failScene(
    code: SceneError,
    path: String,
    message: String = "$code at $path",
): Nothing = throw SceneFault(SceneProblem(code, path), message)

/** Token grammar for local identifiers in portable documents. */
@get:JvmSynthetic public val assetId: Regex = Regex("[a-z0-9_-]{1,48}")

/** Maximum encoded document size in bytes. */
public const val SCENE_BYTE_LIMIT: Int = 256 * 1024
