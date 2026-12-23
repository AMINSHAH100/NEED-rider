"use strict";

const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret, defineString } = require("firebase-functions/params");
const logger = require("firebase-functions/logger");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const Stripe = require("stripe");

initializeApp();

const db = getFirestore();
const auth = getAuth();

// Secrets managed via Firebase Secret Manager (never hardcoded):
//   firebase functions:secrets:set STRIPE_SECRET_KEY
//   firebase functions:secrets:set STRIPE_WEBHOOK_SECRET
const STRIPE_SECRET_KEY = defineSecret("STRIPE_SECRET_KEY");
const STRIPE_WEBHOOK_SECRET = defineSecret("STRIPE_WEBHOOK_SECRET");

// Optional runtime parameters (non-secret)
const STRIPE_TERMINAL_LOCATION_ID = defineString("STRIPE_TERMINAL_LOCATION_ID", {
  default: "tml_GGs7hQAMpPd8lp",
});
const PAY_PORTAL_BASE_URL = defineString("PAY_PORTAL_BASE_URL", {
  default: "",
});

const DEFAULT_TERMINAL_LOCATION_ID = "tml_GGs7hQAMpPd8lp";
const DEFAULT_CURRENCY = "eur";
const MIN_AMOUNT_CENTS = 50; // Stripe minimum for EUR is €0.50
const MAX_AMOUNT_CENTS = 500000; // Safety cap €5,000.00 per delivery order

const COLLECTION_ORDERS = "orders";
const COLLECTION_RIDERS = "riders";
const COLLECTION_ACCOUNTING_TRANSACTIONS = "accounting_transactions";
const COLLECTION_ORDER_PAYMENTS = "order_payments";
const COLLECTION_STRIPE_REQUESTS = "stripe_payment_requests";
const COLLECTION_TERMINAL_REQUESTS = "stripe_terminal_requests";
const COLLECTION_WEBHOOK_EVENTS = "stripe_webhook_events";

const PAID_STATUSES = new Set([
  "paid",
  "succeeded",
  "complete",
  "completed",
  "captured",
  "settled",
]);

const ALLOWED_TERMINAL_CHANNELS = new Set([
  "STRIPE_TAP_TO_PAY",
  "STRIPE_TERMINAL_READER",
]);

/**
 * Returns a configured Stripe client using the server-side secret.
 */
function getStripeClient() {
  const secretKey = (STRIPE_SECRET_KEY.value() || process.env.STRIPE_SECRET_KEY || "").trim();
  if (!secretKey) {
    throw new Error("Missing STRIPE_SECRET_KEY server configuration.");
  }
  return new Stripe(secretKey, {
    apiVersion: "2024-12-18.acacia",
  });
}

function getWebhookSecret() {
  return (STRIPE_WEBHOOK_SECRET.value() || process.env.STRIPE_WEBHOOK_SECRET || "").trim();
}

function getConfiguredLocationId(requestedLocationId) {
  const envDefault = (STRIPE_TERMINAL_LOCATION_ID.value() || DEFAULT_TERMINAL_LOCATION_ID).trim();
  const candidate = typeof requestedLocationId === "string" ? requestedLocationId.trim() : "";
  if (candidate && /^tml_[A-Za-z0-9]+$/.test(candidate)) {
    return candidate;
  }
  return envDefault || DEFAULT_TERMINAL_LOCATION_ID;
}

function getPortalBaseUrl() {
  const configured = (PAY_PORTAL_BASE_URL.value() || process.env.PAY_PORTAL_BASE_URL || "").trim();
  if (configured.startsWith("https://")) {
    return configured.replace(/\/+$/, "");
  }
  try {
    const firebaseConfig = JSON.parse(process.env.FIREBASE_CONFIG || "{}");
    if (firebaseConfig.projectId) {
      return `https://${firebaseConfig.projectId}.web.app`;
    }
  } catch {
    // Ignore malformed FIREBASE_CONFIG
  }
  return "https://example.com";
}

function sanitizeDocId(raw) {
  if (typeof raw !== "string") return "";
  const trimmed = raw.trim();
  if (!trimmed || trimmed.length > 128) return "";
  if (trimmed.includes("/") || trimmed.includes("..") || trimmed.includes("\\")) {
    return "";
  }
  return trimmed;
}

function sanitizeShortString(raw, maxLen = 120) {
  if (typeof raw !== "string") return "";
  return raw.trim().slice(0, maxLen);
}

function toPositiveNumber(val) {
  if (typeof val === "number" && Number.isFinite(val) && val > 0) return val;
  if (typeof val === "string") {
    const parsed = Number.parseFloat(val.replace(",", "."));
    if (Number.isFinite(parsed) && parsed > 0) return parsed;
  }
  return 0;
}

function extractOrderAmountCents(orderData) {
  if (!orderData || typeof orderData !== "object") return 0;
  const containers = [orderData, orderData.data].filter(
    (c) => c && typeof c === "object"
  );
  const keys = [
    "stripeRequestedAmountEuro",
    "codAmount",
    "orderAmountEuro",
    "totalBill",
    "totalAmount",
    "grandTotal",
    "total",
    "amount",
    "orderTotal",
    "totalPrice",
  ];
  for (const container of containers) {
    for (const key of keys) {
      const amount = toPositiveNumber(container[key]);
      if (amount > 0) {
        return Math.round(amount * 100);
      }
    }
  }
  return 0;
}

function isOrderAlreadyPaid(orderData) {
  if (!orderData || typeof orderData !== "object") return false;
  if (orderData.isStripePaid === true) return true;
  const status = sanitizeShortString(
    orderData.paymentStatus ||
      orderData.payment_status ||
      orderData.stripePaymentStatus,
    40
  ).toLowerCase();
  if (PAID_STATUSES.has(status)) return true;
  return orderData.isPaid === true && status !== "unpaid" && status !== "pending";
}

function isOrderCod(orderData) {
  if (!orderData || typeof orderData !== "object") return false;
  const paymentType = sanitizeShortString(
    orderData.paymentType || orderData.paymentMethod || orderData.payment_method,
    60
  ).toLowerCase();
  return (
    paymentType.includes("cash") ||
    paymentType.includes("cod") ||
    paymentType.includes("contrassegno")
  );
}

/**
 * Verifies the Firebase Auth Bearer ID token on rider-facing HTTPS endpoints.
 */
async function verifyCallerAuth(req, res) {
  const authHeader = req.get("authorization") || "";
  if (!authHeader.startsWith("Bearer ")) {
    res.status(401).json({ error: "Missing Authorization Bearer token." });
    return null;
  }
  const idToken = authHeader.slice("Bearer ".length).trim();
  if (!idToken) {
    res.status(401).json({ error: "Empty Authorization Bearer token." });
    return null;
  }
  try {
    return await auth.verifyIdToken(idToken);
  } catch (err) {
    logger.warn("Rejected invalid Firebase ID token", { code: err.code });
    res.status(401).json({ error: "Invalid or expired authentication token." });
    return null;
  }
}

/**
 * Resolves the set of normalized identifiers belonging to the authenticated rider.
 */
async function getCallerRiderIdentifiers(decodedToken) {
  const ids = new Set();
  if (decodedToken.uid) ids.add(String(decodedToken.uid).trim().toLowerCase());
  if (decodedToken.email) ids.add(String(decodedToken.email).trim().toLowerCase());

  if (decodedToken.uid) {
    try {
      const riderSnap = await db.collection(COLLECTION_RIDERS).doc(decodedToken.uid).get();
      if (riderSnap.exists) {
        const d = riderSnap.data() || {};
        for (const field of ["riderId", "uid", "authUid", "email", "id"]) {
          const val = sanitizeShortString(d[field], 128).toLowerCase();
          if (val) ids.add(val);
        }
      }
    } catch (err) {
      logger.warn("Rider profile lookup skipped", { uid: decodedToken.uid, err: err.message });
    }
  }
  return ids;
}

/**
 * Ensures the caller is either an admin or the rider assigned to the order.
 */
function isCallerAuthorizedForOrder(orderData, decodedToken, riderIds) {
  if (decodedToken.admin === true || decodedToken.role === "admin") {
    return true;
  }
  if (!orderData || typeof orderData !== "object") {
    return false;
  }

  const nestedData = orderData.data && typeof orderData.data === "object" ? orderData.data : {};
  const nestedRider = orderData.rider && typeof orderData.rider === "object" ? orderData.rider : {};
  const candidates = [
    orderData.riderId,
    orderData.rider_id,
    orderData.assignedRiderId,
    orderData.assigned_rider_id,
    orderData.acceptedRiderId,
    orderData.driverId,
    orderData.riderEmail,
    orderData.assignedRiderEmail,
    orderData.riderAuthUid,
    orderData.stripeRequestedByRiderId,
    nestedData.riderId,
    nestedData.rider_id,
    nestedData.assignedRiderId,
    nestedData.assigned_rider_id,
    nestedRider.id,
    nestedRider.uid,
    nestedRider.riderId,
    nestedRider.email,
  ];

  for (const candidate of candidates) {
    const normalized = sanitizeShortString(candidate, 128).toLowerCase();
    if (normalized && riderIds.has(normalized)) {
      return true;
    }
  }
  return false;
}

/**
 * Validates HTTP method is POST.
 */
function requirePost(req, res) {
  if (req.method !== "POST") {
    res.set("Allow", "POST");
    res.status(405).json({ error: "Method not allowed. Use POST." });
    return false;
  }
  return true;
}

/**
 * Resolves and validates the EUR charge amount in cents.
 * Prefers the authoritative order amount in Firestore whenever available.
 */
function resolveChargeAmountCents(orderData, reqBody) {
  const serverAmountCents = extractOrderAmountCents(orderData);
  const rawBodyCents = Number.isFinite(Number(reqBody?.amountCents))
    ? Math.round(Number(reqBody.amountCents))
    : 0;
  const rawBodyEuro = toPositiveNumber(reqBody?.amountEuro);
  const clientAmountCents = rawBodyCents > 0 ? rawBodyCents : Math.round(rawBodyEuro * 100);

  const amountCents = serverAmountCents > 0 ? serverAmountCents : clientAmountCents;
  if (!Number.isInteger(amountCents) || amountCents < MIN_AMOUNT_CENTS || amountCents > MAX_AMOUNT_CENTS) {
    return 0;
  }
  return amountCents;
}

// =============================================================================
// 1. Create Stripe Terminal Connection Token (ephemeral, rider-scoped)
// =============================================================================
exports.createTerminalConnectionToken = onRequest(
  {
    secrets: [STRIPE_SECRET_KEY],
    cors: false,
    maxInstances: 10,
  },
  async (req, res) => {
    if (!requirePost(req, res)) return;

    const decodedToken = await verifyCallerAuth(req, res);
    if (!decodedToken) return;

    try {
      const stripe = getStripeClient();
      const body = req.body && typeof req.body === "object" ? req.body : {};
      const locationId = getConfiguredLocationId(body.terminalLocationId || body.locationId);

      const connectionToken = await stripe.terminal.connectionTokens.create({
        location: locationId,
      });

      res.status(200).json({
        secret: connectionToken.secret,
        connectionToken: connectionToken.secret,
        locationId,
      });
    } catch (err) {
      logger.error("createTerminalConnectionToken failed", {
        uid: decodedToken.uid,
        message: err.message,
      });
      res.status(500).json({
        error: "Unable to create Terminal connection token.",
      });
    }
  }
);

// =============================================================================
// 2. Create Stripe Terminal PaymentIntent (EUR, card_present)
// =============================================================================
exports.createTerminalPaymentIntent = onRequest(
  {
    secrets: [STRIPE_SECRET_KEY],
    cors: false,
    maxInstances: 10,
  },
  async (req, res) => {
    if (!requirePost(req, res)) return;

    const decodedToken = await verifyCallerAuth(req, res);
    if (!decodedToken) return;

    const body = req.body && typeof req.body === "object" ? req.body : {};
    const orderId = sanitizeDocId(body.orderId);
    if (!orderId) {
      res.status(400).json({ error: "A valid orderId is required." });
      return;
    }

    try {
      const orderRef = db.collection(COLLECTION_ORDERS).doc(orderId);
      const orderSnap = await orderRef.get();
      if (!orderSnap.exists) {
        res.status(404).json({ error: "Order not found." });
        return;
      }

      const orderData = orderSnap.data() || {};
      const riderIds = await getCallerRiderIdentifiers(decodedToken);
      if (!isCallerAuthorizedForOrder(orderData, decodedToken, riderIds)) {
        res.status(403).json({ error: "Not authorized to collect payment for this order." });
        return;
      }

      if (isOrderAlreadyPaid(orderData)) {
        res.status(409).json({
          error: "Order is already paid.",
          paymentStatus: "PAID",
        });
        return;
      }

      const amountCents = resolveChargeAmountCents(orderData, body);
      if (amountCents === 0) {
        res.status(400).json({ error: "Invalid EUR payment amount (must be €0.50–€5,000.00)." });
        return;
      }

      const locationId = getConfiguredLocationId(body.terminalLocationId || body.locationId);
      const requestedChannel = sanitizeShortString(body.collectionChannel, 40).toUpperCase();
      const collectionChannel = ALLOWED_TERMINAL_CHANNELS.has(requestedChannel)
        ? requestedChannel
        : "STRIPE_TAP_TO_PAY";

      const orderNumber = sanitizeShortString(
        orderData.orderNumber || orderData.order_number || body.orderNumber || orderId,
        64
      );
      const restaurantId = sanitizeShortString(orderData.restaurantId || body.restaurantId, 128);
      const riderId = sanitizeShortString(body.riderId || decodedToken.uid, 128);

      const stripe = getStripeClient();
      const paymentIntent = await stripe.paymentIntents.create({
        amount: amountCents,
        currency: DEFAULT_CURRENCY,
        payment_method_types: ["card_present"],
        capture_method: "automatic",
        description: `Order #${orderNumber}`,
        metadata: {
          orderId,
          orderNumber,
          restaurantId,
          riderId,
          riderAuthUid: decodedToken.uid,
          terminalLocationId: locationId,
          collectionChannel,
          source: "jotpot_rider_app",
        },
      });

      // Persist non-sensitive tracking metadata on the order for live UI sync
      await orderRef.set(
        {
          stripePaymentIntentId: paymentIntent.id,
          stripeTerminalLocationId: locationId,
          stripeCollectionChannel: collectionChannel,
          stripeRequestedAmountEuro: Number((amountCents / 100).toFixed(2)),
          stripeRequestedByRiderId: decodedToken.uid,
          stripeRequestedAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );

      res.status(200).json({
        paymentIntentId: paymentIntent.id,
        id: paymentIntent.id,
        clientSecret: paymentIntent.client_secret,
        client_secret: paymentIntent.client_secret,
        amountCents,
        currency: DEFAULT_CURRENCY,
        locationId,
        collectionChannel,
      });
    } catch (err) {
      logger.error("createTerminalPaymentIntent failed", {
        orderId,
        uid: decodedToken.uid,
        message: err.message,
      });
      res.status(500).json({
        error: "Unable to create Terminal PaymentIntent.",
      });
    }
  }
);

// =============================================================================
// 3. Create Delivery Payment Link (Stripe Checkout Session in EUR for QR)
// =============================================================================
exports.createDeliveryPaymentLink = onRequest(
  {
    secrets: [STRIPE_SECRET_KEY],
    cors: false,
    maxInstances: 10,
  },
  async (req, res) => {
    if (!requirePost(req, res)) return;

    const decodedToken = await verifyCallerAuth(req, res);
    if (!decodedToken) return;

    const body = req.body && typeof req.body === "object" ? req.body : {};
    const orderId = sanitizeDocId(body.orderId);
    if (!orderId) {
      res.status(400).json({ error: "A valid orderId is required." });
      return;
    }

    try {
      const orderRef = db.collection(COLLECTION_ORDERS).doc(orderId);
      const orderSnap = await orderRef.get();
      if (!orderSnap.exists) {
        res.status(404).json({ error: "Order not found." });
        return;
      }

      const orderData = orderSnap.data() || {};
      const riderIds = await getCallerRiderIdentifiers(decodedToken);
      if (!isCallerAuthorizedForOrder(orderData, decodedToken, riderIds)) {
        res.status(403).json({ error: "Not authorized to create a payment link for this order." });
        return;
      }

      if (isOrderAlreadyPaid(orderData)) {
        res.status(409).json({
          error: "Order is already paid.",
          paymentStatus: "PAID",
        });
        return;
      }

      const amountCents = resolveChargeAmountCents(orderData, body);
      if (amountCents === 0) {
        res.status(400).json({ error: "Invalid EUR payment amount (must be €0.50–€5,000.00)." });
        return;
      }

      const orderNumber = sanitizeShortString(
        orderData.orderNumber || orderData.order_number || body.orderNumber || orderId,
        64
      );
      const restaurantId = sanitizeShortString(orderData.restaurantId || body.restaurantId, 128);
      const restaurantName = sanitizeShortString(
        orderData.restaurantName || body.restaurantName || "Delivery Order",
        100
      );
      const riderId = sanitizeShortString(body.riderId || decodedToken.uid, 128);

      const portalBaseUrl = getPortalBaseUrl();
      const encodedOrderId = encodeURIComponent(orderId);
      const successUrl = `${portalBaseUrl}/payment-success?orderId=${encodedOrderId}&session_id={CHECKOUT_SESSION_ID}`;
      const cancelUrl = `${portalBaseUrl}/payment-cancelled?orderId=${encodedOrderId}`;

      const sharedMetadata = {
        orderId,
        orderNumber,
        restaurantId,
        riderId,
        riderAuthUid: decodedToken.uid,
        collectionChannel: "STRIPE_PAYMENT_LINK_QR",
        source: "jotpot_rider_app",
      };

      const stripe = getStripeClient();
      // Note: Do NOT pass "apple_pay" or "google_pay" in payment_method_types.
      // Stripe Checkout automatically presents Apple Pay & Google Pay with "card".
      const session = await stripe.checkout.sessions.create({
        mode: "payment",
        payment_method_types: ["card"],
        client_reference_id: orderId,
        line_items: [
          {
            quantity: 1,
            price_data: {
              currency: DEFAULT_CURRENCY,
              unit_amount: amountCents,
              product_data: {
                name: `Order #${orderNumber}`,
                description: restaurantName,
              },
            },
          },
        ],
        payment_intent_data: {
          description: `Order #${orderNumber}`,
          metadata: sharedMetadata,
        },
        metadata: sharedMetadata,
        success_url: successUrl,
        cancel_url: cancelUrl,
        expires_at: Math.floor(Date.now() / 1000) + 60 * 60, // 1 hour validity
      });

      const paymentIntentId =
        typeof session.payment_intent === "string"
          ? session.payment_intent
          : session.payment_intent?.id || "";
      const paymentLinkId =
        typeof session.payment_link === "string"
          ? session.payment_link
          : session.payment_link?.id || "";

      await orderRef.set(
        {
          stripePaymentRequested: true,
          stripePaymentUrl: session.url,
          paymentLinkUrl: session.url,
          stripeCheckoutSessionId: session.id,
          stripeCollectionChannel: "STRIPE_PAYMENT_LINK_QR",
          stripeRequestedAmountEuro: Number((amountCents / 100).toFixed(2)),
          stripeRequestedByRiderId: decodedToken.uid,
          stripeRequestedAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
          ...(paymentIntentId ? { stripePaymentIntentId: paymentIntentId } : {}),
          ...(paymentLinkId ? { stripePaymentLinkId: paymentLinkId } : {}),
        },
        { merge: true }
      );

      res.status(200).json({
        url: session.url,
        paymentUrl: session.url,
        checkoutUrl: session.url,
        sessionId: session.id,
        paymentIntentId,
        paymentLinkId,
        amountCents,
        currency: DEFAULT_CURRENCY,
      });
    } catch (err) {
      logger.error("createDeliveryPaymentLink failed", {
        orderId,
        uid: decodedToken.uid,
        message: err.message,
      });
      res.status(500).json({
        error: "Unable to create delivery payment link.",
      });
    }
  }
);

// =============================================================================
// 4. Stripe Webhook Handler (updates orders/{orderId} & accounting in real time)
// =============================================================================
async function markOrderAndLedgerPaid({
  eventId,
  eventType,
  orderId,
  amountCents,
  paymentChannel,
  paymentIntentId,
  checkoutSessionId,
  paymentLinkId,
  metadata,
}) {
  const cleanOrderId = sanitizeDocId(orderId);
  if (!cleanOrderId) {
    logger.warn("Stripe webhook event missing valid orderId", { eventId, eventType });
    return;
  }

  const eventRef = db.collection(COLLECTION_WEBHOOK_EVENTS).doc(eventId);
  const orderRef = db.collection(COLLECTION_ORDERS).doc(cleanOrderId);

  const shouldProcess = await db.runTransaction(async (tx) => {
    const [eventSnap, orderSnap] = await Promise.all([tx.get(eventRef), tx.get(orderRef)]);

    if (eventSnap.exists) {
      return false; // Idempotent skip on Stripe retry
    }

    const existingOrder = orderSnap.exists ? orderSnap.data() || {} : {};
    const existingAmountCents = extractOrderAmountCents(existingOrder);
    const finalAmountCents = amountCents > 0 ? amountCents : existingAmountCents;
    const paidAmountEuro = Number((finalAmountCents / 100).toFixed(2));
    const wasCod = existingOrder.convertedFromCod === true || isOrderCod(existingOrder);
    const nowMillis = Date.now();

    const channel =
      sanitizeShortString(
        paymentChannel || existingOrder.stripeCollectionChannel || existingOrder.paymentChannel,
        64
      ) || "STRIPE_PAYMENT_LINK_QR";

    const riderAuthUid = sanitizeShortString(
      metadata.riderAuthUid || existingOrder.stripeRequestedByRiderId || existingOrder.riderAuthUid,
      128
    );
    const riderId = sanitizeShortString(
      metadata.riderId || existingOrder.riderId || riderAuthUid,
      128
    );
    const orderNumber = sanitizeShortString(
      metadata.orderNumber || existingOrder.orderNumber || existingOrder.order_number || cleanOrderId,
      64
    );
    const restaurantId = sanitizeShortString(
      metadata.restaurantId || existingOrder.restaurantId,
      128
    );
    const restaurantName = sanitizeShortString(existingOrder.restaurantName, 120);
    const customerName = sanitizeShortString(existingOrder.customerName, 120);

    const orderPatch = {
      paymentStatus: "PAID",
      stripePaymentStatus: "succeeded",
      isPaid: true,
      isStripePaid: true,
      isBankPaid: true,
      paymentMethod: "STRIPE",
      paymentType: "STRIPE_PAID",
      paymentChannel: channel,
      convertedFromCod: wasCod,
      codCollectedEuro: 0.0,
      paidAmountEuro,
      stripePaidAmountEuro: paidAmountEuro,
      stripePaidAtMillis: nowMillis,
      paidAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    };
    if (paymentIntentId) orderPatch.stripePaymentIntentId = paymentIntentId;
    if (checkoutSessionId) orderPatch.stripeCheckoutSessionId = checkoutSessionId;
    if (paymentLinkId) orderPatch.stripePaymentLinkId = paymentLinkId;
    if (riderAuthUid) orderPatch.paidViaRiderId = riderAuthUid;

    tx.set(orderRef, orderPatch, { merge: true });

    const accountingDoc = {
      transactionId: `stripe_${cleanOrderId}`,
      orderId: cleanOrderId,
      orderNumber,
      restaurantId,
      restaurantName,
      customerName,
      riderId,
      riderAuthUid,
      amountEuro: paidAmountEuro,
      currency: "EUR",
      provider: "STRIPE",
      paymentMethod: "STRIPE",
      paymentChannel: channel,
      paymentStatus: "PAID",
      settlementStatus: "CAPTURED",
      convertedFromCod: wasCod,
      riderCashInHandDelta: 0.0,
      recordedSource: "stripe_webhook",
      stripeEventId: eventId,
      stripeEventType: eventType,
      createdAtMillis: nowMillis,
      updatedAt: FieldValue.serverTimestamp(),
    };
    if (paymentIntentId) accountingDoc.stripePaymentIntentId = paymentIntentId;
    if (checkoutSessionId) accountingDoc.stripeCheckoutSessionId = checkoutSessionId;
    if (paymentLinkId) accountingDoc.stripePaymentLinkId = paymentLinkId;

    tx.set(
      db.collection(COLLECTION_ACCOUNTING_TRANSACTIONS).doc(`stripe_${cleanOrderId}`),
      accountingDoc,
      { merge: true }
    );
    tx.set(
      db.collection(COLLECTION_ORDER_PAYMENTS).doc(cleanOrderId),
      accountingDoc,
      { merge: true }
    );

    tx.set(eventRef, {
      eventId,
      eventType,
      orderId: cleanOrderId,
      paymentIntentId: paymentIntentId || "",
      checkoutSessionId: checkoutSessionId || "",
      amountCents: finalAmountCents,
      processedAt: FieldValue.serverTimestamp(),
    });

    return true;
  });

  if (!shouldProcess) {
    logger.info("Duplicate Stripe webhook event skipped", { eventId, orderId: cleanOrderId });
    return;
  }

  // Update any matching rider request tracking docs for real-time listeners
  const requestPatch = {
    status: "paid",
    paymentStatus: "PAID",
    isStripePaid: true,
    updatedAt: FieldValue.serverTimestamp(),
    ...(paymentIntentId ? { stripePaymentIntentId: paymentIntentId } : {}),
    ...(checkoutSessionId ? { stripeCheckoutSessionId: checkoutSessionId } : {}),
    ...(paymentLinkId ? { stripePaymentLinkId: paymentLinkId } : {}),
  };

  const [qrReqsSnap, termReqsSnap] = await Promise.all([
    db.collection(COLLECTION_STRIPE_REQUESTS).where("orderId", "==", cleanOrderId).get(),
    db.collection(COLLECTION_TERMINAL_REQUESTS).where("orderId", "==", cleanOrderId).get(),
  ]);

  const batch = db.batch();
  let batchCount = 0;
  for (const snap of [qrReqsSnap, termReqsSnap]) {
    for (const doc of snap.docs) {
      batch.set(doc.ref, requestPatch, { merge: true });
      batchCount += 1;
    }
  }
  if (batchCount > 0) {
    await batch.commit();
  }
}

async function markPaymentRequestFailed(orderId, paymentIntentId, failureMessage) {
  const cleanOrderId = sanitizeDocId(orderId);
  if (!cleanOrderId) return;

  const failPatch = {
    stripePaymentStatus: "failed",
    stripeLastFailureMessage: sanitizeShortString(failureMessage, 240),
    updatedAt: FieldValue.serverTimestamp(),
    ...(paymentIntentId ? { stripePaymentIntentId: paymentIntentId } : {}),
  };

  await db.collection(COLLECTION_ORDERS).doc(cleanOrderId).set(failPatch, { merge: true });

  const termSnap = await db
    .collection(COLLECTION_TERMINAL_REQUESTS)
    .where("orderId", "==", cleanOrderId)
    .get();
  if (!termSnap.empty) {
    const batch = db.batch();
    for (const doc of termSnap.docs) {
      batch.set(
        doc.ref,
        {
          status: "failed",
          paymentStatus: "FAILED",
          failureMessage: sanitizeShortString(failureMessage, 240),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
    await batch.commit();
  }
}

exports.stripeWebhook = onRequest(
  {
    secrets: [STRIPE_SECRET_KEY, STRIPE_WEBHOOK_SECRET],
    cors: false,
    maxInstances: 10,
  },
  async (req, res) => {
    if (!requirePost(req, res)) return;

    const sig = req.get("stripe-signature");
    const webhookSecret = getWebhookSecret();
    if (!sig || !webhookSecret) {
      logger.error("Webhook signature or secret missing");
      res.status(400).send("Webhook signature verification failed.");
      return;
    }

    let event;
    try {
      const stripe = getStripeClient();
      event = stripe.webhooks.constructEvent(req.rawBody, sig, webhookSecret);
    } catch (err) {
      logger.warn("Stripe webhook signature verification failed", { message: err.message });
      res.status(400).send("Webhook signature verification failed.");
      return;
    }

    try {
      switch (event.type) {
        case "payment_intent.succeeded": {
          const paymentIntent = event.data.object;
          const metadata = paymentIntent.metadata || {};
          const orderId = metadata.orderId || "";
          const amountCents = Number(paymentIntent.amount_received || paymentIntent.amount || 0);
          const channel = metadata.collectionChannel || "STRIPE_TAP_TO_PAY";

          await markOrderAndLedgerPaid({
            eventId: event.id,
            eventType: event.type,
            orderId,
            amountCents,
            paymentChannel: channel,
            paymentIntentId: paymentIntent.id,
            checkoutSessionId: "",
            paymentLinkId: "",
            metadata,
          });
          break;
        }

        case "checkout.session.completed": {
          const session = event.data.object;
          // Only mark PAID when Stripe confirms funds are settled
          if (session.payment_status !== "paid") {
            logger.info("Checkout session completed but not yet paid", {
              eventId: event.id,
              sessionId: session.id,
              paymentStatus: session.payment_status,
            });
            break;
          }
          const metadata = session.metadata || {};
          const orderId = metadata.orderId || session.client_reference_id || "";
          const amountCents = Number(session.amount_total || 0);
          const paymentIntentId =
            typeof session.payment_intent === "string"
              ? session.payment_intent
              : session.payment_intent?.id || "";
          const paymentLinkId =
            typeof session.payment_link === "string"
              ? session.payment_link
              : session.payment_link?.id || "";

          await markOrderAndLedgerPaid({
            eventId: event.id,
            eventType: event.type,
            orderId,
            amountCents,
            paymentChannel: metadata.collectionChannel || "STRIPE_PAYMENT_LINK_QR",
            paymentIntentId,
            checkoutSessionId: session.id,
            paymentLinkId,
            metadata,
          });
          break;
        }

        case "payment_intent.payment_failed": {
          const paymentIntent = event.data.object;
          const metadata = paymentIntent.metadata || {};
          const orderId = metadata.orderId || "";
          const failureMessage =
            paymentIntent.last_payment_error?.message || "Payment failed.";
          await markPaymentRequestFailed(orderId, paymentIntent.id, failureMessage);
          break;
        }

        default:
          // Acknowledge unhandled event types cleanly
          break;
      }

      res.status(200).json({ received: true });
    } catch (err) {
      logger.error("stripeWebhook processing error", {
        eventId: event.id,
        eventType: event.type,
        message: err.message,
      });
      res.status(500).json({ error: "Webhook processing failed." });
    }
  }
);
