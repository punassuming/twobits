package com.twobits.pricedrop.testing

import android.content.ComponentName
import android.content.Intent
import androidx.room.ExperimentalRoomApi
import androidx.room.MultiInstanceInvalidationService
import androidx.test.core.app.ApplicationProvider
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/**
 * The app's Room database enables multi-instance invalidation, which binds to Room's own
 * service. Robolectric doesn't bind services by itself, so hand it a real binder from
 * that service. Call before the database is first injected.
 */
@OptIn(ExperimentalRoomApi::class)
fun bindRoomInvalidationService() {
    val app = ApplicationProvider.getApplicationContext<android.app.Application>()
    val component = ComponentName(app, MultiInstanceInvalidationService::class.java)
    val service = Robolectric.setupService(MultiInstanceInvalidationService::class.java)
    val binder = service.onBind(Intent().setComponent(component))
    shadowOf(app).setComponentNameAndServiceForBindService(component, binder)
}
