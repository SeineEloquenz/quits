package nz.eloque.quits

import android.app.Application
import nz.eloque.quits.di.initKoin
import nz.eloque.quits.domain.receipt.ReceiptOcr
import nz.eloque.quits.ocr.OnnxReceiptOcr
import nz.eloque.quits.sync.SyncWorker
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

class QuitsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initKoin {
            androidContext(this@QuitsApplication)
            if (OnnxReceiptOcr.supported) modules(module { single<ReceiptOcr> { OnnxReceiptOcr(androidContext()) } })
        }
        SyncWorker.schedulePeriodic(this)
    }
}
