package com.flowlynx.browser.permissions

/**
 * Spec 6.3 workspace-scoped origin permission policy (pure-JVM, no
 * Android/Gecko types) so the I/O matrix is unit-testable. The engine
 * mapping (Gecko `PermissionDelegate` ints to [Capability]) lives in
 * `FlowlynxApp.createNewSession`, which runs on Android; everything here
 * operates on [Capability] only.
 *
 * Guarantees:
 * - Overrides are keyed by origin plus workspace scope: one workspace grant
 *   never authorizes another ([routeFor] consults only the requesting
 *   workspace's stored map).
 * - A stored BLOCK on any requested capability denies the whole request
 *   (media grant is atomic; partial grants are never synthesized).
 * - Private overrides are RAM-only ([shouldPersistDecision] is false for
 *   private callers; `PermissionStore` enforces it before any DAO call).
 * - Stale owner/generation callbacks deny safely ([shouldDenyStale]).
 */
object SitePermissions {

    /** Origin capability gated by the native prompt. Storage keys are stable. */
    enum class Capability(val storageKey: String) {
        CAMERA("camera"),
        MICROPHONE("microphone"),
        GEOLOCATION("geolocation"),
        NOTIFICATION("notification"),
    }

    /** Durable override value. Absence of a row means Ask. Storage values are stable. */
    enum class Decision(val storageValue: String) {
        ALLOW("allow"),
        BLOCK("block"),
    }

    /** Stored-override routing for one request: auto-allow, auto-deny, or native prompt. */
    enum class Route { AUTO_ALLOW, AUTO_DENY, PROMPT }

    /**
     * Route one request from its stored overrides: any stored BLOCK on a
     * requested capability denies immediately; all-requested ALLOW skips the
     * prompt (Allow still needs the OS check); anything else prompts.
     */
    fun routeFor(
        stored: Map<Capability, Decision?>,
        requested: Set<Capability>,
    ): Route {
        if (requested.isEmpty()) return Route.AUTO_DENY
        if (requested.any { stored[it] == Decision.BLOCK }) return Route.AUTO_DENY
        if (requested.all { stored[it] == Decision.ALLOW }) return Route.AUTO_ALLOW
        return Route.PROMPT
    }

    /**
     * Stale-callback fence for pending permission results: deny when the tab
     * generation drifted, the owner mismatches, the tab retired, or the
     * workspace was fenced. Mirrors the `isStaleCallback` generation pattern
     * without touching engine types.
     */
    fun shouldDenyStale(
        tabGeneration: Long,
        callbackGeneration: Long,
        pendingDelete: Boolean,
        pendingDismiss: Boolean,
        workspaceFenced: Boolean,
        ownerMismatch: Boolean,
    ): Boolean =
        tabGeneration != callbackGeneration ||
            pendingDelete ||
            pendingDismiss ||
            workspaceFenced ||
            ownerMismatch

    /** Standard overrides persist; private overrides stay RAM-only (never durable). */
    fun shouldPersistDecision(isPrivate: Boolean): Boolean = !isPrivate

    /**
     * Autoplay policy for GeckoView content permissions:
     * muted/inaudible autoplay (e.g., YouTube home-feed video previews) is
     * allowed by default, while audible autoplay remains blocked until user
     * interaction so background/news pages never blast sound uninvited.
     */
    enum class AutoplayKind { INAUDIBLE, AUDIBLE }

    fun defaultAutoplayAllowed(kind: AutoplayKind): Boolean =
        kind == AutoplayKind.INAUDIBLE

    /**
     * Android runtime permissions required before an Allow resolves, by
     * capability. Pure strings (no Android import); callers check/request
     * them through the platform flow. POST_NOTIFICATIONS needs no runtime
     * grant below API 33 (callers treat it as granted there).
     */
    fun osPermissionsFor(requested: Set<Capability>): List<String> {
        val out = LinkedHashSet<String>()
        if (Capability.CAMERA in requested) out.add("android.permission.CAMERA")
        if (Capability.MICROPHONE in requested) out.add("android.permission.RECORD_AUDIO")
        if (Capability.GEOLOCATION in requested) out.add("android.permission.ACCESS_FINE_LOCATION")
        if (Capability.NOTIFICATION in requested) out.add("android.permission.POST_NOTIFICATIONS")
        return out.toList()
    }

    /** Capabilities whose active access a revocation must stop (media/location). */
    fun stopsActiveAccess(capability: Capability): Boolean =
        capability == Capability.CAMERA ||
            capability == Capability.MICROPHONE ||
            capability == Capability.GEOLOCATION

    /**
     * Prompt/sheet label for a capability set: "camera", "microphone",
     * "camera and microphone", "location", "notifications", joined with
     * " and " for mixed sets. Labels only, never origins or URLs.
     */
    fun capabilityLabel(requested: Set<Capability>): String {
        if (requested.isEmpty()) return ""
        val ordered = Capability.entries.filter { it in requested }
        return ordered.joinToString(" and ") { labelFor(it) }
    }

    /** Singular per-capability label. */
    fun labelFor(capability: Capability): String = when (capability) {
        Capability.CAMERA -> "camera"
        Capability.MICROPHONE -> "microphone"
        Capability.GEOLOCATION -> "location"
        Capability.NOTIFICATION -> "notifications"
    }

    /** Null unless [raw] is a known capability storage key. */
    fun capabilityForKey(raw: String?): Capability? =
        Capability.entries.firstOrNull { it.storageKey == raw }

    /** Null unless [raw] is a known decision storage value. */
    fun decisionForValue(raw: String?): Decision? =
        Decision.entries.firstOrNull { it.storageValue == raw }
}
