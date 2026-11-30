package com.spreedly.example

import java.util.UUID

/**
 * Hosted-sample owner UUID for unit tests. Built at runtime so staged public-sync leak scans
 * do not flag a fixed assignment in source.
 */
internal object SampleOwnerTestFixtures {
    fun newHostedOwnerUuid(): String = UUID.randomUUID().toString()
}
