package com.twobits.billing

import android.app.Activity
import android.content.Context
import com.revenuecat.purchases.CustomerInfo
import com.revenuecat.purchases.Offerings
import com.revenuecat.purchases.Package
import com.revenuecat.purchases.PurchaseParams
import com.revenuecat.purchases.Purchases
import com.revenuecat.purchases.PurchasesConfiguration
import com.revenuecat.purchases.PurchasesError
import com.revenuecat.purchases.interfaces.PurchaseCallback
import com.revenuecat.purchases.interfaces.ReceiveCustomerInfoCallback
import com.revenuecat.purchases.interfaces.ReceiveOfferingsCallback
import com.revenuecat.purchases.models.StoreTransaction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class BillingManager(
    context: Context,
    private val config: BillingConfig,
) {
    private val _subscriptionTier = MutableStateFlow<SubscriptionTier>(SubscriptionTier.Free)
    val subscriptionTier: StateFlow<SubscriptionTier> = _subscriptionTier.asStateFlow()

    private val storePricesState = MutableStateFlow<StorePrices?>(null)

    /** Play's prices for the Pro plans, null until [refreshStorePrices] succeeds. */
    val storePrices: StateFlow<StorePrices?> = storePricesState.asStateFlow()

    init {
        Purchases.configure(PurchasesConfiguration.Builder(context, config.revenueCatPublicKey).build())
    }

    /** Returns true if RevenueCat was reached and the tier updated; false on failure. */
    suspend fun refreshStatus(): Boolean =
        runCatching { fetchCustomerInfo() }
            .onSuccess { _subscriptionTier.value = it.toTier() }
            .isSuccess

    /**
     * Loads the monthly and annual Pro prices from the current offering, so the paywall can show
     * Play's price in the user's own currency. Keeps the last good value on failure.
     */
    suspend fun refreshStorePrices(): StorePrices? =
        runCatching {
            val packages = fetchOfferings().current?.availablePackages.orEmpty()
            StorePrices(
                monthly = packages.firstOrNull { it.isMonthly() }?.storePrice(),
                annual = packages.firstOrNull { it.isAnnual() }?.storePrice(),
            )
        }.onSuccess { storePricesState.value = it }
            .getOrNull()

    suspend fun getMonthlyPackage(): Package? =
        runCatching {
            val offerings = fetchOfferings()
            offerings.current?.availablePackages?.firstOrNull { it.isMonthly() }
        }.getOrNull()

    suspend fun getAnnualPackage(): Package? =
        runCatching {
            val offerings = fetchOfferings()
            offerings.current?.availablePackages?.firstOrNull { it.isAnnual() }
        }.getOrNull()

    suspend fun purchase(
        activity: Activity,
        pkg: Package,
    ): Result<SubscriptionTier> =
        runCatching {
            val customerInfo = purchasePackage(activity, pkg)
            val tier = customerInfo.toTier()
            _subscriptionTier.value = tier
            tier
        }

    fun getAppUserId(): String = Purchases.sharedInstance.appUserID

    suspend fun restorePurchases(): Result<SubscriptionTier> =
        runCatching {
            val customerInfo = doRestorePurchases()
            val tier = customerInfo.toTier()
            _subscriptionTier.value = tier
            tier
        }

    private suspend fun fetchCustomerInfo(): CustomerInfo =
        suspendCancellableCoroutine { cont ->
            Purchases.sharedInstance.getCustomerInfo(
                object : ReceiveCustomerInfoCallback {
                    override fun onReceived(customerInfo: CustomerInfo) = cont.resume(customerInfo)

                    override fun onError(error: PurchasesError) = cont.resumeWithException(Exception(error.message))
                },
            )
        }

    private suspend fun fetchOfferings(): Offerings =
        suspendCancellableCoroutine { cont ->
            Purchases.sharedInstance.getOfferings(
                object : ReceiveOfferingsCallback {
                    override fun onReceived(offerings: Offerings) = cont.resume(offerings)

                    override fun onError(error: PurchasesError) = cont.resumeWithException(Exception(error.message))
                },
            )
        }

    private suspend fun purchasePackage(
        activity: Activity,
        pkg: Package,
    ): CustomerInfo =
        suspendCancellableCoroutine { cont ->
            Purchases.sharedInstance.purchase(
                PurchaseParams.Builder(activity, pkg).build(),
                object : PurchaseCallback {
                    override fun onCompleted(
                        storeTransaction: StoreTransaction,
                        customerInfo: CustomerInfo,
                    ) = cont.resume(customerInfo)

                    override fun onError(
                        error: PurchasesError,
                        userCancelled: Boolean,
                    ) {
                        val ex =
                            if (userCancelled) {
                                PurchaseCancelledException()
                            } else {
                                Exception(error.message)
                            }
                        cont.resumeWithException(ex)
                    }
                },
            )
        }

    private suspend fun doRestorePurchases(): CustomerInfo =
        suspendCancellableCoroutine { cont ->
            Purchases.sharedInstance.restorePurchases(
                object : ReceiveCustomerInfoCallback {
                    override fun onReceived(customerInfo: CustomerInfo) = cont.resume(customerInfo)

                    override fun onError(error: PurchasesError) = cont.resumeWithException(Exception(error.message))
                },
            )
        }

    private fun Package.isMonthly(): Boolean = identifier == "\$rc_monthly" || product.sku.contains("monthly")

    private fun Package.isAnnual(): Boolean = identifier == "\$rc_annual" || product.sku.contains("annual")

    private fun Package.storePrice(): StorePrice =
        StorePrice(
            formatted = product.price.formatted,
            amountMicros = product.price.amountMicros,
            currencyCode = product.price.currencyCode,
        )

    private fun CustomerInfo.toTier(): SubscriptionTier =
        if (entitlements[config.proEntitlementId]?.isActive == true) {
            SubscriptionTier.Pro
        } else {
            SubscriptionTier.Free
        }
}
