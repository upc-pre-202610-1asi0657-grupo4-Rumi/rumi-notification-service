package com.rumi.notification.application;

import java.util.UUID;

/**
 * A platform SMS accepted: the campaign (the id of the preview) and how many members get it.
 */
public record PlatformSmsReceipt(UUID campaignId, int recipients) {
}
