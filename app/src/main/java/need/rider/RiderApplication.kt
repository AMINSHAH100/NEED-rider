package need.rider

import android.app.Application
import com.stripe.stripeterminal.TerminalApplicationDelegate
import com.stripe.stripeterminal.taptopay.TapToPay

class RiderApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Skip normal app initialization when running inside Stripe's isolated :stripetaptopay process.
        if (TapToPay.isInTapToPayProcess()) {
            return
        }
        TerminalApplicationDelegate.onCreate(this)
    }
}
