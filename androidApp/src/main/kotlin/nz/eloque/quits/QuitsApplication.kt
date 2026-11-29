package nz.eloque.quits

import android.app.Application
import nz.eloque.quits.data.ocr.PaddleOcr
import nz.eloque.quits.di.initKoin
import nz.eloque.quits.domain.receipt.ReceiptOcr
import nz.eloque.quits.ocr.AndroidOcrRuntime
import nz.eloque.quits.sync.SyncWorker
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

class QuitsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initKoin {
            androidContext(this@QuitsApplication)
            if (AndroidOcrRuntime.supported) modules(module { single<ReceiptOcr> { PaddleOcr(AndroidOcrRuntime(androidContext())) } })
        }
        SyncWorker.schedulePeriodic(this)
    }
}
