package com.prismtv.launcher.system

import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Clears apps' caches the way Settings' Clear Cache does. It never runs inside Prism TV: Android lets only its
 * shell user and root clear other apps' caches (DELETE_CACHE_FILES), so Settings › Storage starts this class as
 * the shell, through Shizuku, root or the TV's own USB debugging ([AppStorage.cleanerCommand]):
 *
 *     CLASSPATH=<Prism TV's APK> app_process /system/bin com.prismtv.launcher.system.CacheCleaner <package>…
 *
 * For each package it asks Android's package manager (IPackageManager.deleteApplicationCacheFiles, the call
 * behind Settings' button, there since Android 4) to delete the app's cache and code cache, waits for the
 * answer, and prints "cleared <package>" or "failed <package>: <why>"; then "done". App data, sign-ins and
 * settings stay. It works the same on every Android version, where `pm clear --cache-only` only exists from
 * Android 13, and clears a whole list in one go.
 *
 * app_process runs outside Android's app sandbox, so the package manager's internal interface is reachable by
 * reflection; nothing here is compiled against it.
 */
object CacheCleaner {
    const val ClassName = "com.prismtv.launcher.system.CacheCleaner"
    private const val ObserverName = "android.content.pm.IPackageDataObserver"
    private val SafePackage = Regex("[A-Za-z0-9_.]+")

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            val binder = Class.forName("android.os.ServiceManager")
                .getMethod("getService", String::class.java)
                .invoke(null, "package") as IBinder
            val pm = Class.forName("android.content.pm.IPackageManager\$Stub")
                .getMethod("asInterface", IBinder::class.java)
                .invoke(null, binder) ?: error("no package manager")
            val observerClass = Class.forName(ObserverName)
            // From the (public) interface, not the private proxy class, so the call is allowed.
            val delete = Class.forName("android.content.pm.IPackageManager")
                .getMethod("deleteApplicationCacheFiles", String::class.java, observerClass)
            for (pkg in args) {
                if (!pkg.matches(SafePackage)) continue
                val answer = Answer()
                val observer = Proxy.newProxyInstance(CacheCleaner::class.java.classLoader, arrayOf(observerClass)) { proxy, m, a ->
                    when (m.name) {
                        "asBinder" -> answer
                        "onRemoveCompleted" -> {
                            answer.finish(a?.getOrNull(1) as? Boolean ?: false)
                            null
                        }
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === a?.getOrNull(0)
                        "toString" -> "CacheCleaner.Observer"
                        else -> null
                    }
                }
                try {
                    delete.invoke(pm, pkg, observer)
                    when (answer.await()) {
                        true -> println("cleared $pkg")
                        false -> println("failed $pkg: Android said no")
                        null -> println("failed $pkg: no answer")
                    }
                } catch (e: InvocationTargetException) {
                    val t = e.targetException ?: e
                    println("failed $pkg: ${t.javaClass.simpleName} ${t.message.orEmpty()}")
                }
            }
            println("done")
        } catch (t: Throwable) {
            println("error: ${t.javaClass.simpleName} ${t.message.orEmpty()}")
        }
        System.out.flush()
        // Binder threads would keep the process alive.
        System.exit(0)
    }

    /**
     * The observer's binder: Android calls onRemoveCompleted(String packageName, boolean succeeded), the
     * interface's only (one-way) method, once the cache is gone.
     */
    private class Answer : Binder() {
        private val latch = CountDownLatch(1)
        @Volatile
        private var ok = false

        fun finish(result: Boolean) {
            ok = result
            latch.countDown()
        }

        fun await(): Boolean? = if (latch.await(10, TimeUnit.SECONDS)) ok else null

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == IBinder.FIRST_CALL_TRANSACTION) {
                data.enforceInterface(ObserverName)
                data.readString()
                finish(data.readInt() != 0)
                return true
            }
            return super.onTransact(code, data, reply, flags)
        }
    }
}
