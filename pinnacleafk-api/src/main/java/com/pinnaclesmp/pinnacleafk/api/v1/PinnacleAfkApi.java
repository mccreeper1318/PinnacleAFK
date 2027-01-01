package com.pinnaclesmp.pinnacleafk.api.v1;

import org.bukkit.plugin.Plugin;
import java.util.Optional;
import java.util.UUID;

/** Provider-owned Bukkit service. Call on the server thread. No external state mutations. */
public interface PinnacleAfkApi {

    ApiVersion version();

    UUID providerId();

    boolean isAfk(UUID playerId);

    Optional<AfkSession> session(UUID playerId);

    AfkSnapshot snapshot();

    boolean isCurrent(AfkSession session);

    /**
     * Returns before any renderer callback. Store the handle before explicit reconciliation.
     * Provider-initiated late reconciliation starts no earlier than the next server tick.
     * Registration grants no display rights. A competing registration is rejected.
     */
    Optional<AfkDisplayRegistration> registerRenderer(
        Plugin owner,
        AfkDisplayRenderer renderer
    );
}
