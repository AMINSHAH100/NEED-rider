package com.example

import com.example.data.FirebaseRiderService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderBroadcastFilterTest {

    @Test
    fun `order explicitly disabled is always rejected`() {
        assertFalse(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = false, restaurantEnabled = true))
        assertFalse(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = false, restaurantEnabled = false))
        assertFalse(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = false, restaurantEnabled = null))
    }

    @Test
    fun `restaurant disabled rejects order even if order flag is true or missing`() {
        assertFalse(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = true, restaurantEnabled = false))
        assertFalse(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = null, restaurantEnabled = false))
    }

    @Test
    fun `restaurant enabled allows order when order flag is true or missing`() {
        assertTrue(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = true, restaurantEnabled = true))
        assertTrue(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = null, restaurantEnabled = true))
    }

    @Test
    fun `missing restaurant doc falls back strictly to order flag`() {
        assertTrue(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = true, restaurantEnabled = null))
        assertFalse(FirebaseRiderService.isOrderPlatformRiderAllowed(orderFlag = null, restaurantEnabled = null))
    }

    @Test
    fun `incoming order status accepts cooking searching_rider dispatched and handover variants`() {
        assertTrue(FirebaseRiderService.isEligibleIncomingOrderStatus("cooking"))
        assertTrue(FirebaseRiderService.isEligibleIncomingOrderStatus("searching_rider"))
        assertTrue(FirebaseRiderService.isEligibleIncomingOrderStatus("dispatched"))
        assertTrue(FirebaseRiderService.isEligibleIncomingOrderStatus("READY_FOR_PICKUP"))
        assertTrue(FirebaseRiderService.isEligibleIncomingOrderStatus("Ready For Handover"))
        assertFalse(FirebaseRiderService.isEligibleIncomingOrderStatus("RIDER_ASSIGNED"))
        assertFalse(FirebaseRiderService.isEligibleIncomingOrderStatus("DELIVERED"))
    }

    @Test
    fun `picked up status differentiates pre-pickup from out for delivery`() {
        assertFalse(FirebaseRiderService.isPickedUpOrderStatus("RIDER_ASSIGNED"))
        assertTrue(FirebaseRiderService.isPickedUpOrderStatus("OUT_FOR_DELIVERY"))
        assertTrue(FirebaseRiderService.isPickedUpOrderStatus("picked_up"))
    }

    @Test
    fun `private rider receives only their assigned restaurant orders`() {
        assertTrue(
            FirebaseRiderService.isOrderEligibleForRider(
                riderIsPlatform = false,
                riderRestaurantId = "rest_123",
                orderRestaurantId = "rest_123",
                orderFlag = false,
                restaurantEnabled = false
            )
        )
        assertFalse(
            FirebaseRiderService.isOrderEligibleForRider(
                riderIsPlatform = false,
                riderRestaurantId = "rest_123",
                orderRestaurantId = "rest_999",
                orderFlag = true,
                restaurantEnabled = true
            )
        )
    }

    @Test
    fun `take away and dine in variants are strictly rejected as non delivery`() {
        listOf(
            "take_away", "TakeAway", "takeaway", "take-out", "dine_in",
            "Dine In", "pickup", "self_pickup", "asporto", "tavolo", "al_tavolo", "ritiro_in_sede"
        ).forEach { nonDelivery ->
            assertTrue("Expected $nonDelivery to be non-delivery", FirebaseRiderService.isNonDeliveryOrderType(nonDelivery))
            assertFalse("Expected $nonDelivery not to pass delivery type check", FirebaseRiderService.isExplicitDeliveryOrderType(nonDelivery))
        }

        listOf("delivery", "HOME_DELIVERY", "rider_delivery", "consegna_a_domicilio").forEach { deliveryType ->
            assertFalse("Expected $deliveryType not to be non-delivery", FirebaseRiderService.isNonDeliveryOrderType(deliveryType))
            assertTrue("Expected $deliveryType to pass delivery type check", FirebaseRiderService.isExplicitDeliveryOrderType(deliveryType))
        }
    }

    @Test
    fun `computeDistanceAndEta computes real Haversine distance and travel ETA from coordinates`() {
        val rest = 43.5933 to 10.4735
        val cust = 43.6150 to 10.4950
        val (distKm, etaMins) = FirebaseRiderService.computeDistanceAndEta(
            explicitDistanceKm = null,
            explicitDistanceMeters = null,
            explicitEtaMinutes = null,
            restCoords = rest,
            custCoords = cust
        )
        assertTrue("Expected distance > 2.5 km, got $distKm", distKm in 2.5..3.5)
        assertTrue("Expected realistic ETA > 10 mins, got $etaMins", etaMins in 10..20)
    }

    @Test
    fun `resolveDeliveryFees routes 100 percent of deliveryFee and tips to platform and excludes them from rider earnings`() {
        val (platformFeeFromOrder, earningFromOrder, platformTip) = FirebaseRiderService.resolveDeliveryFees(
            explicitDeliveryFee = FirebaseRiderService.parseFlexibleDouble("€3,50"),
            explicitRiderEarning = 4.50, // legacy pre-summed deliveryFee + tip should be stripped
            restaurantDefaultFee = null,
            surgeBonus = 0.50,
            tip = 1.00,
            distanceKm = 2.4,
            totalBill = 25.0,
            subtotal = 21.5
        )
        assertTrue(platformFeeFromOrder == 3.50)
        assertTrue(earningFromOrder == 0.50) // surge only; deliveryFee & tip excluded
        assertTrue(platformTip == 1.00)

        val (fallbackPlatformFee, fallbackRiderEarning, fallbackPlatformTip) = FirebaseRiderService.resolveDeliveryFees(
            explicitDeliveryFee = 0.0,
            explicitRiderEarning = 0.0,
            restaurantDefaultFee = null,
            surgeBonus = 0.0,
            tip = 2.00,
            distanceKm = 2.4,
            totalBill = 0.0,
            subtotal = 0.0
        )
        assertTrue("Expected positive platform delivery fee fallback, got $fallbackPlatformFee", fallbackPlatformFee == 3.70)
        assertTrue("Expected rider earning to exclude fee and tips, got $fallbackRiderEarning", fallbackRiderEarning == 0.0)
        assertTrue("Expected 100% tip routed to platform, got $fallbackPlatformTip", fallbackPlatformTip == 2.00)
    }

    @Test
    fun `parsePayoutSettingsFromMaps parses default payout and active zone overrides across schemas`() {
        val docs = listOf(
            Triple(
                "settings",
                "rider_payout",
                mapOf<String, Any?>(
                    "defaultPayoutPerOrder" to "€2,00",
                    "zoneOverrides" to listOf(
                        mapOf(
                            "zone" to "Pisa",
                            "country" to "Italy",
                            "payout" to 2.75,
                            "isActive" to true
                        ),
                        mapOf(
                            "zone" to "Livorno",
                            "country" to "IT",
                            "payoutEuro" to 2.50,
                            "active" to true
                        ),
                        mapOf(
                            "zone" to "Firenze",
                            "country" to "Italy",
                            "payout" to 3.50,
                            "isActive" to false
                        )
                    )
                )
            )
        )

        val settings = FirebaseRiderService.parsePayoutSettingsFromMaps(docs)
        assertTrue("Expected default 2.00, got ${settings.defaultPayoutEuro}", settings.defaultPayoutEuro == 2.00)
        assertTrue("Expected 3 parsed overrides, got ${settings.zoneOverrides.size}", settings.zoneOverrides.size == 3)

        // Exact zone match (Pisa)
        val (pisaPay, pisaLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Pisa",
            city = "",
            country = "Italy",
            restaurantAddress = "Via Santa Maria 10",
            customerAddress = "Via Roma 5"
        )
        assertTrue("Expected Pisa override 2.75, got $pisaPay", pisaPay == 2.75)
        assertTrue(pisaLabel == "Pisa")

        // Address / City match (Livorno in address with country alias Italy matching IT)
        val (livornoPay, livornoLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "",
            city = "",
            country = "Italy",
            restaurantAddress = "Piazza Cavour 4, Livorno",
            customerAddress = "Via Grande 22, Livorno"
        )
        assertTrue("Expected Livorno override 2.50, got $livornoPay", livornoPay == 2.50)
        assertTrue(livornoLabel == "Livorno")

        // Inactive override (Firenze) must fall back to global default (€2.00)
        val (firenzePay, firenzeLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Firenze",
            city = "Firenze",
            country = "Italy",
            restaurantAddress = "Via dei Calzaiuoli, Firenze",
            customerAddress = "Piazza Duomo, Firenze"
        )
        assertTrue("Expected fallback 2.00 for inactive Firenze override, got $firenzePay", firenzePay == 2.00)
        assertTrue(firenzeLabel.isEmpty())

        // Unmatched city falls back to global default (€2.00)
        val (otherPay, otherLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Lucca",
            city = "Lucca",
            country = "Italy",
            restaurantAddress = "Via Fillungo, Lucca",
            customerAddress = "Lucca Centro"
        )
        assertTrue("Expected fallback 2.00 for Lucca, got $otherPay", otherPay == 2.00)
        assertTrue(otherLabel.isEmpty())
    }

    @Test
    fun `parsePayoutSettingsFromMaps supports map-keyed zone overrides and nested business settings`() {
        val docs = listOf(
            Triple(
                "settings",
                "business",
                mapOf<String, Any?>(
                    "riderPayout" to mapOf(
                        "default" to 1.80,
                        "zoneOverrides" to mapOf(
                            "Pisa" to 2.25,
                            "Collesalvetti" to mapOf("payoutPerOrder" to 2.40, "isActive" to true)
                        )
                    )
                )
            )
        )
        val settings = FirebaseRiderService.parsePayoutSettingsFromMaps(docs)
        assertTrue("Expected default 1.80, got ${settings.defaultPayoutEuro}", settings.defaultPayoutEuro == 1.80)
        val (collePay, colleLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "",
            city = "Collesalvetti",
            country = "",
            restaurantAddress = "",
            customerAddress = ""
        )
        assertTrue("Expected 2.40, got $collePay", collePay == 2.40)
        assertTrue(colleLabel == "Collesalvetti")
    }

    @Test
    fun `parsePayoutSettingsFromMaps parses perKmRate and includedDistanceKm and computes distance payout`() {
        val docs = listOf(
            Triple(
                "settings",
                "rider_payout",
                mapOf<String, Any?>(
                    "defaultPayoutPerOrder" to 2.00,
                    "perKmRate" to 0.50,
                    "includedDistanceKm" to 2.0,
                    "zoneOverrides" to listOf(
                        mapOf(
                            "zone" to "Livorno",
                            "country" to "Italy",
                            "payout" to 2.50,
                            "perKmRate" to 0.60,
                            "includedDistanceKm" to 1.5,
                            "isActive" to true
                        ),
                        mapOf(
                            "zone" to "Collesalvetti",
                            "country" to "Italy",
                            "perKmRate" to 0.70,
                            "isActive" to true
                        )
                    )
                )
            )
        )

        val settings = FirebaseRiderService.parsePayoutSettingsFromMaps(docs)
        assertTrue(settings.defaultPayoutEuro == 2.00)
        assertTrue(settings.perKmRateEuro == 0.50)
        assertTrue(settings.includedDistanceKm == 2.0)

        // Within free/included distance (1.5 km <= 2.0 km) -> base only (€2.00)
        val (shortDefaultPay, _) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Lucca",
            distanceKm = 1.5
        )
        assertTrue("Expected 2.00 within included km, got $shortDefaultPay", shortDefaultPay == 2.00)

        // Beyond free distance (5.0 km -> 3.0 extra km * 0.50 = 1.50 + 2.00 = 3.50)
        val (longDefaultPay, _) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Lucca",
            distanceKm = 5.0
        )
        assertTrue("Expected 3.50 for 5km global, got $longDefaultPay", longDefaultPay == 3.50)

        // Livorno override: base 2.50 + (4.0 - 1.5) * 0.60 = 2.50 + 1.50 = 4.00
        val (livornoPay, livornoLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Livorno",
            distanceKm = 4.0
        )
        assertTrue("Expected 4.00 for Livorno 4km, got $livornoPay", livornoPay == 4.00)
        assertTrue(livornoLabel == "Livorno")

        // Collesalvetti per-km-only override: inherits global base 2.00 & included 2.0 + 2.0 * 0.70 = 3.40
        val (collePay, colleLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = settings,
            zoneName = "Collesalvetti (Province of Livorno Zone)",
            distanceKm = 4.0
        )
        assertTrue("Expected 3.40 for Collesalvetti per-km override, got $collePay", collePay == 3.40)
        assertTrue(colleLabel == "Collesalvetti")
    }

    @Test
    fun `Collesalvetti Province of Livorno Zone matches Collesalvetti or Livorno and never falls back to Pisa`() {
        // Case 1: Only Livorno and Pisa overrides active -> "Collesalvetti (Province of Livorno Zone)" must match Livorno, NOT Pisa
        val livornoAndPisaSettings = FirebaseRiderService.parsePayoutSettingsFromMaps(
            listOf(
                Triple(
                    "settings",
                    "rider_payout",
                    mapOf<String, Any?>(
                        "defaultPayoutPerOrder" to 2.00,
                        "perKmRate" to 0.50,
                        "includedDistanceKm" to 1.0,
                        "zoneOverrides" to listOf(
                            mapOf("zone" to "Pisa", "country" to "Italy", "payout" to 2.75, "isActive" to true),
                            mapOf("zone" to "Livorno", "country" to "Italy", "payout" to 2.50, "isActive" to true)
                        )
                    )
                )
            )
        )

        val (payFromZone, labelFromZone) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = livornoAndPisaSettings,
            zoneName = "Collesalvetti (Province of Livorno Zone)",
            city = "",
            country = "Italy",
            restaurantAddress = "Via Santa Maria 10, Pisa",
            customerAddress = "Via Pisa 14, 57014 Collesalvetti (Province of Livorno Zone)",
            distanceKm = 3.0,
            restaurantZoneOrCity = "Pisa"
        )
        assertTrue("Expected Livorno match 2.50 + 2*0.50 = 3.50, got $payFromZone ($labelFromZone)", payFromZone == 3.50)
        assertTrue("Expected Livorno label, got $labelFromZone", labelFromZone == "Livorno")

        // Case 2: Neither Collesalvetti nor Livorno override exists (only Pisa exists) -> must fall back to Global Default, never Pisa
        val pisaOnlySettings = FirebaseRiderService.parsePayoutSettingsFromMaps(
            listOf(
                Triple(
                    "settings",
                    "rider_payout",
                    mapOf<String, Any?>(
                        "defaultPayoutPerOrder" to 2.00,
                        "perKmRate" to 0.50,
                        "includedDistanceKm" to 1.0,
                        "zoneOverrides" to listOf(
                            mapOf("zone" to "Pisa", "country" to "Italy", "payout" to 2.75, "isActive" to true)
                        )
                    )
                )
            )
        )

        val (fallbackPay, fallbackLabel) = FirebaseRiderService.resolveConfiguredRiderPayout(
            settings = pisaOnlySettings,
            zoneName = "Collesalvetti (Province of Livorno Zone)",
            city = "Collesalvetti",
            country = "Italy",
            restaurantAddress = "Via Roma 1, Pisa",
            customerAddress = "Via Pisa 14, 57014 Collesalvetti (Province of Livorno Zone)",
            distanceKm = 3.0,
            restaurantZoneOrCity = "Pisa"
        )
        assertTrue("Expected Global Default 2.00 + 2*0.50 = 3.00, got $fallbackPay ($fallbackLabel)", fallbackPay == 3.00)
        assertTrue("Expected empty matched label, got $fallbackLabel", fallbackLabel.isEmpty())
    }
}
