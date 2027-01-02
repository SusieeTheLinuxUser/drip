package io.github.susieethelinuxuser.drip

import android.app.Application
import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.MbankCsv
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.data.DripDatabase
import io.github.susieethelinuxuser.drip.data.Repository

class DripApp : Application() {
    val reminders by lazy { Reminders(this) }
    val widgets by lazy { Widgets(this) }
    val lock by lazy { AppLock(this) }
    private val merchants by lazy { Merchants(Brands.all) }
    val repository by lazy { Repository(DripDatabase.open(this), MbankCsv, { merchants }, preferences = getSharedPreferences("rules", MODE_PRIVATE)) }
}
