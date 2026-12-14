package com.speedtracker.data

import android.app.Activity
import android.content.Context
import android.widget.Toast
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Gestor de compras integradas de Google Play (Pago Único de por vida).
 * Producto en Google Play Console: "vbtlab_pro_lifetime" (USD 9.99).
 */
object PlayBillingManager : PurchasesUpdatedListener {

    const val PRODUCT_ID_PRO_LIFETIME = "vbtlab_pro_lifetime"

    private var billingClient: BillingClient? = null
    private var appContext: Context? = null
    private var cachedProductDetails: ProductDetails? = null

    private val _formattedPrice = MutableStateFlow("USD 9.99")
    val formattedPrice: StateFlow<String> = _formattedPrice.asStateFlow()

    private val _isStoreReady = MutableStateFlow(false)
    val isStoreReady: StateFlow<Boolean> = _isStoreReady.asStateFlow()

    fun initialize(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (billingClient != null) {
            if (billingClient?.isReady == true) {
                queryExistingPurchases(ctx)
                queryProductDetails()
            } else {
                connect(ctx)
            }
            return
        }

        billingClient = BillingClient.newBuilder(ctx)
            .setListener(this)
            .enablePendingPurchases(
                PendingPurchasesParams.newBuilder()
                    .enableOneTimeProducts()
                    .build()
            )
            .enableAutoServiceReconnection()
            .build()

        connect(ctx)
    }

    private fun connect(ctx: Context) {
        billingClient?.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(billingResult: BillingResult) {
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    _isStoreReady.value = true
                    queryProductDetails()
                    queryExistingPurchases(ctx)
                } else {
                    _isStoreReady.value = false
                }
            }

            override fun onBillingServiceDisconnected() {
                _isStoreReady.value = false
            }
        })
    }

    private fun queryProductDetails() {
        val client = billingClient ?: return
        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(PRODUCT_ID_PRO_LIFETIME)
                .setProductType(BillingClient.ProductType.INAPP)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        client.queryProductDetailsAsync(params) { billingResult, productDetailsResult ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val details = productDetailsResult.productDetailsList.firstOrNull {
                    it.productId == PRODUCT_ID_PRO_LIFETIME
                }
                cachedProductDetails = details
                details?.oneTimePurchaseOfferDetails?.formattedPrice?.let { price ->
                    _formattedPrice.value = price
                }
            }
        }
    }

    fun queryExistingPurchases(context: Context, notifyUserIfNone: Boolean = false) {
        val client = billingClient ?: return
        if (!client.isReady) {
            connect(context.applicationContext)
            return
        }
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.INAPP)
            .build()

        client.queryPurchasesAsync(params) { billingResult, purchases ->
            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                val validPurchase = purchases.firstOrNull {
                    it.products.contains(PRODUCT_ID_PRO_LIFETIME) &&
                        it.purchaseState == Purchase.PurchaseState.PURCHASED
                }
                if (validPurchase != null) {
                    handlePurchased(context, validPurchase, showToast = notifyUserIfNone)
                } else if (notifyUserIfNone) {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(
                            context,
                            "No se encontraron compras previas de VBTLab Pro en esta cuenta de Google.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    fun launchPurchaseFlow(activity: Activity) {
        val client = billingClient
        if (client == null || !client.isReady) {
            Toast.makeText(
                activity,
                "Conectando con Google Play Store... Intenta de nuevo en un segundo.",
                Toast.LENGTH_SHORT
            ).show()
            initialize(activity)
            return
        }

        val details = cachedProductDetails
        if (details != null) {
            val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .build()
            val flowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(listOf(productParams))
                .build()
            client.launchBillingFlow(activity, flowParams)
        } else {
            // Reintentar cargar detalles del producto antes de mostrar aviso
            val productList = listOf(
                QueryProductDetailsParams.Product.newBuilder()
                    .setProductId(PRODUCT_ID_PRO_LIFETIME)
                    .setProductType(BillingClient.ProductType.INAPP)
                    .build()
            )
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(productList)
                .build()
            client.queryProductDetailsAsync(params) { billingResult, productDetailsResult ->
                val loaded = productDetailsResult.productDetailsList.firstOrNull {
                    it.productId == PRODUCT_ID_PRO_LIFETIME
                }
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && loaded != null) {
                    cachedProductDetails = loaded
                    val flowParams = BillingFlowParams.newBuilder()
                        .setProductDetailsParamsList(
                            listOf(
                                BillingFlowParams.ProductDetailsParams.newBuilder()
                                    .setProductDetails(loaded)
                                    .build()
                            )
                        )
                        .build()
                    client.launchBillingFlow(activity, flowParams)
                } else {
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        Toast.makeText(
                            activity,
                            "Producto aún no disponible. Asegúrate de instalar desde Google Play.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: MutableList<Purchase>?) {
        val ctx = appContext ?: return
        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK && purchases != null) {
            purchases.forEach { purchase ->
                if (purchase.products.contains(PRODUCT_ID_PRO_LIFETIME) &&
                    purchase.purchaseState == Purchase.PurchaseState.PURCHASED
                ) {
                    handlePurchased(ctx, purchase, showToast = true)
                }
            }
        } else if (billingResult.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) {
            AppSubscriptionManager.setPro(ctx, true)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(ctx, "¡VBTLab Pro restaurado correctamente!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun handlePurchased(context: Context, purchase: Purchase, showToast: Boolean) {
        AppSubscriptionManager.setPro(context, true)
        if (!purchase.isAcknowledged) {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.purchaseToken)
                .build()
            billingClient?.acknowledgePurchase(ackParams) { /* acknowledged */ }
        }
        if (showToast) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(context, "¡Bienvenido a VBTLab Pro! ⚡", Toast.LENGTH_LONG).show()
            }
        }
    }
}
