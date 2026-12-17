package com.pvpreview.compat;

import org.polyfrost.oneconfig.api.config.v1.ConfigEntrypoint;

/**
 * Discovered automatically by OneConfig via the "oneconfig:config" Fabric entrypoint.
 * Never loaded by Fabric when OneConfig is not present.
 */
public class PvPReviewOneConfigEntrypoint implements ConfigEntrypoint {
    @Override
    public void registerConfigs(Context context) {
        context.register(new PvPReviewOneConfig());
    }
}
