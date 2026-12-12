package com.oplist.errands

import android.app.Application

class ErrandsApp : Application() {
    val controller: AppController by lazy { AppController(this) }
}
