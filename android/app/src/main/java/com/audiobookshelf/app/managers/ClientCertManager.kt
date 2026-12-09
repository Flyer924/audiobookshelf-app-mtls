package com.audiobookshelf.app.managers

import android.app.Activity
import android.content.Context
import android.security.KeyChain
import android.util.Log
import android.webkit.ClientCertRequest
import okhttp3.OkHttpClient
import java.net.Socket
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * mTLS (client certificate) support, Android only.
 *
 * The certificate is taken from the Android system certificate store
 * (Settings > Security > Encryption & credentials > Install a certificate > VPN & app user certificate).
 * The app never sees a password or a .p12 file; it only stores the *alias* (name) of the
 * certificate the user picked, and asks Android for the key when a TLS handshake needs it.
 *
 * How the different parts of the app are covered:
 *  - WebView (the UI itself, socket.io live updates, cover images in the UI):
 *      [handleWebViewRequest] is called from MainActivity's WebViewClient. The first time the
 *      server asks for a certificate, Android's "Choose certificate" dialog is shown and the
 *      choice is remembered.
 *  - OkHttp (native API calls in ApiHandler, downloads in InternalDownloadManager):
 *      those clients are built with [withClientCert].
 *  - HttpURLConnection (Capacitor's native HTTP, which the JS uses for the server connect screen and
 *    most API calls; ExoPlayer audio streaming; Glide cover art for notification/widget/Android Auto):
 *      [init] installs our SSLSocketFactory as the HttpsURLConnection default.
 *
 * When the app starts and no certificate has been chosen yet, Android's "Choose certificate" dialog
 * is shown ([ensureCertChosen]). Until one is chosen, no certificate is sent, exactly as before.
 * To pick a different certificate, clear the app's storage (or reinstall).
 */
object ClientCertManager {
  private const val TAG = "ClientCertManager"
  private const val PREFS_NAME = "mtls"
  private const val PREF_ALIAS = "client_cert_alias"

  private var appContext: Context? = null

  /** Key + certificate chain loaded from the KeyChain, cached so we don't ask Android on every handshake. */
  private class KeyMaterial(val alias: String, val key: PrivateKey, val chain: Array<X509Certificate>)
  @Volatile private var cached: KeyMaterial? = null

  /** The system's normal trust manager, so server certificates are still validated exactly as before. */
  val trustManager: X509TrustManager by lazy {
    val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
    tmf.init(null as KeyStore?)
    tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
  }

  /** TLS context that presents our client certificate (if one is chosen) and uses the default trust. */
  val sslContext: SSLContext by lazy {
    SSLContext.getInstance("TLS").apply { init(arrayOf(KeyChainKeyManager), arrayOf(trustManager), null) }
  }

  /**
   * Call once at startup (MainActivity and PlayerNotificationService both call it, because
   * Android Auto can start the player service without the activity). Safe to call repeatedly.
   */
  @Synchronized
  fun init(context: Context) {
    if (appContext != null) return
    appContext = context.applicationContext
    // Makes ExoPlayer (DefaultHttpDataSource) and Glide, which both use HttpURLConnection, send the certificate.
    HttpsURLConnection.setDefaultSSLSocketFactory(sslContext.socketFactory)
  }

  /** Use on an OkHttpClient.Builder so that client sends the client certificate. */
  fun OkHttpClient.Builder.withClientCert(): OkHttpClient.Builder =
    sslSocketFactory(sslContext.socketFactory, trustManager)

  /**
   * Called from MainActivity at startup. Most of the app's requests (including the server connect
   * screen) are made natively, not by the WebView, so we can't wait for the WebView to ask:
   * if no usable certificate is saved yet, show Android's certificate picker right away.
   * If the user cancels, they are asked again the next time the app starts.
   */
  fun ensureCertChosen(activity: Activity) {
    thread(name = "mtls-startup") {
      if (loadKeyMaterial() == null) {
        // Nothing saved, or the saved certificate was removed from Android: (re)ask.
        if (getSavedAlias() != null) forgetAlias()
        activity.runOnUiThread { promptForCert(activity, null, -1) {} }
      }
    }
  }

  /**
   * Called by the WebView when the server asks for a client certificate.
   * Uses the saved certificate, or shows Android's certificate picker if none is saved yet.
   */
  fun handleWebViewRequest(activity: Activity, request: ClientCertRequest) {
    val answerWithChoice = { alias: String? ->
      if (alias == null) request.cancel() else proceedWithSavedCert(request) { request.cancel() }
    }
    if (getSavedAlias() != null) {
      proceedWithSavedCert(request) {
        // Saved cert no longer works (e.g. it was removed from Settings): ask the user again.
        activity.runOnUiThread { promptForCert(activity, request.host, request.port, answerWithChoice) }
      }
    } else {
      promptForCert(activity, request.host, request.port, answerWithChoice)
    }
  }

  /**
   * Shows the system "Choose certificate" dialog and saves the choice. Must be called on the UI thread.
   * [onResult] gets the chosen alias, or null if the user cancelled (called on a background thread).
   */
  private fun promptForCert(activity: Activity, host: String?, port: Int, onResult: (String?) -> Unit) {
    // keyTypes/issuers are passed as null (show all certificates). WebView reports key types like
    // "ECDSA" while KeyChain expects "EC", so filtering on them can hide a valid certificate.
    KeyChain.choosePrivateKeyAlias(activity, { alias ->
      if (alias == null) {
        Log.w(TAG, "User did not choose a client certificate")
      } else {
        saveAlias(alias)
      }
      onResult(alias)
    }, null, null, host, port, null)
  }

  /** Loads the key on a background thread (KeyChain calls are not allowed on the UI thread) and answers the WebView. */
  private fun proceedWithSavedCert(request: ClientCertRequest, onFailure: () -> Unit) {
    thread(name = "mtls-webview") {
      val material = loadKeyMaterial()
      if (material != null) {
        request.proceed(material.key, material.chain)
      } else {
        forgetAlias()
        onFailure()
      }
    }
  }

  private fun prefs() = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  private fun getSavedAlias(): String? = prefs()?.getString(PREF_ALIAS, null)

  private fun saveAlias(alias: String) {
    Log.i(TAG, "Using client certificate '$alias'")
    prefs()?.edit()?.putString(PREF_ALIAS, alias)?.apply()
    cached = null
  }

  private fun forgetAlias() {
    Log.w(TAG, "Forgetting client certificate alias")
    prefs()?.edit()?.remove(PREF_ALIAS)?.apply()
    cached = null
  }

  /**
   * Returns the key and certificate chain for the saved alias, or null if none is saved or it can't
   * be loaded. Blocking: never call on the UI thread (TLS handshakes already run on background threads).
   *
   * Deliberately NOT synchronized: KeyChain needs the main thread to answer, so holding a lock here
   * that the main thread might also want (e.g. in [init]) deadlocks the app at startup. Two threads
   * loading at the same moment is harmless; both get the same key and one simply wins the cache.
   */
  private fun loadKeyMaterial(): KeyMaterial? {
    val ctx = appContext ?: return null
    val alias = getSavedAlias() ?: return null
    cached?.let { if (it.alias == alias) return it }
    return try {
      val key = KeyChain.getPrivateKey(ctx, alias)
      val chain = KeyChain.getCertificateChain(ctx, alias)
      if (key == null || chain.isNullOrEmpty()) {
        Log.e(TAG, "Client certificate '$alias' not available")
        null
      } else {
        KeyMaterial(alias, key, chain).also { cached = it }
      }
    } catch (e: Exception) {
      Log.e(TAG, "Failed to load client certificate '$alias'", e)
      null
    }
  }

  /**
   * Key manager used by our SSLContext. During a handshake, Java asks it which certificate to send;
   * we answer with the one the user chose, or none at all if nothing is chosen.
   */
  private object KeyChainKeyManager : X509ExtendedKeyManager() {
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?): String? =
      loadKeyMaterial()?.alias

    override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?): String? =
      loadKeyMaterial()?.alias

    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? =
      loadKeyMaterial()?.let { arrayOf(it.alias) }

    override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
      loadKeyMaterial()?.takeIf { it.alias == alias }?.chain

    override fun getPrivateKey(alias: String?): PrivateKey? =
      loadKeyMaterial()?.takeIf { it.alias == alias }?.key

    // We are only ever the client, never a TLS server.
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
  }
}
