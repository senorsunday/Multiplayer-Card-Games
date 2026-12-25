package com.cardgames.app.ui

import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.multiplayer.ConnectionBucket
import com.cardgames.core.multiplayer.ConnectionKind

/** The name of a Seat's connection in the app's language. */
internal fun connectionLabel(kind: ConnectionKind, localeTag: String): String =
    GameplayLocalization.app("connection_${kind.name}", localeTag)

/** The name of a group of connections: Local, Same-room or Remote. */
internal fun connectionBucketLabel(bucket: ConnectionBucket, localeTag: String): String =
    GameplayLocalization.app("connectionGroup_${bucket.name}", localeTag)
