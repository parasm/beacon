package local.beacon.tv

import android.app.Application
import local.beacon.tv.data.Repo

class BeaconApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
    }
}
