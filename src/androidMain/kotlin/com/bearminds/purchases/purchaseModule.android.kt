package com.bearminds.purchases

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module

actual val platformPurchaseModule: Module = module {

    single {
        CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }

    single<NetworkConnectivity> {
        AndroidNetworkConnectivity(androidContext())
    }

    single<PurchaseHelper> {
        AndroidPurchaseHelper()
    }

    single<PurchaseStateManager> {
        PurchaseStateManagerImpl(
            purchaseHelper = get(),
            scope = get(),
            entitlementId = get(named(entitlementsKey))
        )
    }
}