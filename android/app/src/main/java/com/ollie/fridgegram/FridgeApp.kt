package com.ollie.fridgegram

import android.app.Application

/**
 * Process entry point. The native engine is owned by [AppViewModel] so its
 * lifetime tracks the UI; this class exists for future crash reporting hooks.
 */
class FridgeApp : Application()
