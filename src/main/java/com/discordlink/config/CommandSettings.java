package com.discordlink.config;

public record CommandSettings(
        boolean areYouLinkedEnabled,
        String areYouLinkedName,
        String areYouLinkedDescription,
        String areYouLinkedUserOption,
        boolean alinkEnabled,
        String alinkName,
        String alinkDescription,
        String alinkUserOption,
        String alinkPlayerOption,
        boolean aunlinkEnabled,
        String aunlinkName,
        String aunlinkDescription,
        String aunlinkUserOption,
        String aunlinkPlayerOption
) {
}
