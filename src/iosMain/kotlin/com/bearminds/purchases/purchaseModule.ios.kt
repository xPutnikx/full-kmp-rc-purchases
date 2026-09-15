package com.bearminds.purchases

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import org.koin.dsl.module

actual val platformPurchaseModule: Module = module {
    single {
        CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }

    single<NetworkConnectivity> {
        IosNetworkConnectivity()
    }

    single<PurchaseHelper> {
        IOSPurchaseHelper(scope = get())
    }

    single<PurchaseStateManager> {
        PurchaseStateManagerImpl(
            purchaseHelper = get(),
            scope = get(),
            entitlementId = get(named(entitlementsKey))
        )
    }
}