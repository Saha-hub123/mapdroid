package org.mapdroid

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.floatingactionbutton.FloatingActionButton
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Marker
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.location.LocationComponent
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity() {

    private lateinit var mapView: MapView
    private var mapLibreMap: MapLibreMap? = null
    private var currentMarker: Marker? = null
    private var locationComponent: LocationComponent? = null
    private var pmTilesServer: PmTilesHttpServer? = null
    private var pmTilesFile: RandomAccessFile? = null
    private var pmTilesReaderHeader: PmTilesReader.Header? = null
    private var pmTilesSetupStarted = false

    private lateinit var tvCurrentStyle: TextView
    private lateinit var tvCoordinates: TextView
    private lateinit var btnStyle: MaterialButton
    private lateinit var fabZoomIn: FloatingActionButton
    private lateinit var fabZoomOut: FloatingActionButton
    private lateinit var fabMyLocation: FloatingActionButton

    data class StyleItem(val name: String, val url: String)

    private val availableStyles = listOf(
        StyleItem("Supabase PMTiles", "supabase-pmtiles"),
        StyleItem("MapLibre Demo", "https://demotiles.maplibre.org/style.json"),
        StyleItem("OSM Bright", "https://tiles.openfreemap.org/styles/bright"),
        StyleItem("OSM Liberty", "https://tiles.openfreemap.org/styles/liberty"),
        StyleItem("OSM Positron", "https://tiles.openfreemap.org/styles/positron")
    )
    private var currentStyleIndex = 0

    companion object {
        private const val PERMISSION_REQUEST_LOCATION = 1001
        private val INDONESIA_CENTER = LatLng(-6.2088, 106.8456)
        private val SUKASARI_CENTER = LatLng(-6.8603109, 107.5858805)
        private const val PMTILES_CACHE_NAME = "kec-sukasari-v2.pmtiles"
        private const val PMTILES_URL =
            "https://odppzfwkmfbfprlroozf.supabase.co/storage/v1/object/public/pmtiles/kec-sukasari.pmtiles"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        MapLibre.getInstance(this)
        setContentView(R.layout.activity_main)

        mapView = findViewById(R.id.mapView)
        tvCurrentStyle = findViewById(R.id.tvCurrentStyle)
        tvCoordinates = findViewById(R.id.tvCoordinates)
        btnStyle = findViewById(R.id.btnStyle)
        fabZoomIn = findViewById(R.id.fabZoomIn)
        fabZoomOut = findViewById(R.id.fabZoomOut)
        fabMyLocation = findViewById(R.id.fabMyLocation)

        mapView.onCreate(savedInstanceState)

        setupControls()

        mapView.getMapAsync { map ->
            mapLibreMap = map
            setupMap()
        }
    }

    private fun setupControls() {
        fabZoomIn.setOnClickListener {
            mapLibreMap?.animateCamera(CameraUpdateFactory.zoomIn())
        }

        fabZoomOut.setOnClickListener {
            mapLibreMap?.animateCamera(CameraUpdateFactory.zoomOut())
        }

        fabMyLocation.setOnClickListener {
            enableUserLocation()
        }

        btnStyle.setOnClickListener {
            switchMapStyle()
        }
    }

    private fun setupMap() {
        val currentStyle = availableStyles[currentStyleIndex]
        loadStyle(currentStyle)

        val initialPosition = CameraPosition.Builder()
            .target(SUKASARI_CENTER)
            .zoom(12.0)
            .build()
        mapLibreMap?.cameraPosition = initialPosition

        mapLibreMap?.addOnMapClickListener { point ->
            onMapClicked(point)
            true
        }
    }

    private fun loadStyle(styleItem: StyleItem) {
        tvCurrentStyle.text = "Style: ${styleItem.name}"
        if (styleItem.url == "supabase-pmtiles") {
            loadPmTilesStyle()
            return
        }
        mapLibreMap?.setStyle(Style.Builder().fromUri(styleItem.url)) { style ->
            if (hasLocationPermission()) {
                activateLocation(style)
            }
        }
    }

    private fun loadPmTilesStyle() {
        val server = pmTilesServer
        if (server != null) {
            val header = pmTilesReaderHeader ?: return
            val styleJson = createPmTilesStyle(server.port, header.minZoom, header.maxZoom)
            mapLibreMap?.setStyle(Style.Builder().fromJson(styleJson)) { style ->
                if (hasLocationPermission()) {
                    activateLocation(style)
                }
            }
            return
        }

        tvCurrentStyle.text = "Style: Mengunduh PMTiles dari Supabase..."
        if (!pmTilesSetupStarted) {
            pmTilesSetupStarted = true
            Thread {
                try {
                    val cacheFile = preparePmTilesFile()
                    pmTilesFile = RandomAccessFile(cacheFile, "r")
                    val reader = PmTilesReader(pmTilesFile!!)
                    pmTilesReaderHeader = reader.header
                    val serverInstance = PmTilesHttpServer(reader)
                    serverInstance.start()
                    pmTilesServer = serverInstance
                    runOnUiThread {
                        tvCurrentStyle.text = "Style: Supabase PMTiles"
                        val styleJson = createPmTilesStyle(
                            serverInstance.port,
                            reader.header.minZoom,
                            reader.header.maxZoom
                        )
                        mapLibreMap?.setStyle(Style.Builder().fromJson(styleJson)) { style ->
                            if (hasLocationPermission()) {
                                activateLocation(style)
                            }
                        }
                        Toast.makeText(this, "PMTiles Sukasari siap", Toast.LENGTH_SHORT).show()
                    }
                } catch (exception: Exception) {
                    exception.printStackTrace()
                    pmTilesSetupStarted = false
                    runOnUiThread {
                        tvCurrentStyle.text = "Style: PMTiles gagal dimuat"
                        Toast.makeText(
                            this,
                            "Gagal memuat PMTiles dari Supabase",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }.start()
        }
    }

    private fun preparePmTilesFile(): File {
        val file = File(cacheDir, PMTILES_CACHE_NAME)
        if (file.exists() && file.length() > 127 && hasValidPmTilesHeader(file)) return file

        val tempFile = File(cacheDir, "kec-sukasari.pmtiles.download")
        tempFile.delete()
        val connection = URL(PMTILES_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 30_000
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            connection.disconnect()
            throw IllegalStateException("PMTiles download returned ${connection.responseCode}")
        }
        connection.inputStream.use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
        }
        connection.disconnect()
        if (!hasValidPmTilesHeader(tempFile)) {
            tempFile.delete()
            throw IllegalStateException("Downloaded PMTiles file has an invalid header")
        }
        if (!tempFile.renameTo(file)) {
            tempFile.copyTo(file, overwrite = true)
            tempFile.delete()
        }
        return file
    }

    private fun hasValidPmTilesHeader(file: File): Boolean {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(8)
                raf.readFully(magic)
                String(magic, 0, 7) == "PMTiles" && (magic[7].toInt() and 0xff) == 3
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun createPmTilesStyle(port: Int, minZoom: Int, maxZoom: Int): String {
        val tileUrl = "http://127.0.0.1:$port/tiles/{z}/{x}/{y}.pbf"
        return """
            {
              "version": 8,
              "name": "Sukasari PMTiles",
              "glyphs": "https://protomaps.github.io/basemaps-assets/fonts/{fontstack}/{range}.pbf",
              "sources": {
                "sukasari": {
                  "type": "vector",
                  "tiles": ["$tileUrl"],
                  "minzoom": $minZoom,
                  "maxzoom": $maxZoom,
                  "attribution": "OpenStreetMap"
                }
              },
              "layers": [
                {"id":"background","type":"background","paint":{"background-color":"#f4f1ea"}},
                {"id":"landcover","type":"fill","source":"sukasari","source-layer":"landcover","paint":{"fill-color":"#dfe8d2","fill-opacity":0.8}},
                {"id":"landuse","type":"fill","source":"sukasari","source-layer":"landuse","paint":{"fill-color":"#e9e3cf","fill-opacity":0.7}},
                {"id":"earth","type":"fill","source":"sukasari","source-layer":"earth","paint":{"fill-color":"#f4f1ea","fill-opacity":1}},
                {"id":"water","type":"fill","source":"sukasari","source-layer":"water","paint":{"fill-color":"#a8d8e8","fill-opacity":1}},
                {"id":"buildings","type":"fill","source":"sukasari","source-layer":"buildings","minzoom":11,"paint":{"fill-color":"#d7cbbb","fill-outline-color":"#c2b39e","fill-opacity":0.9}},
                {"id":"roads-casing","type":"line","source":"sukasari","source-layer":"roads","minzoom":3,"layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#ffffff","line-width":{"stops":[[5,1],[12,5],[15,10]]}}},
                {"id":"roads","type":"line","source":"sukasari","source-layer":"roads","minzoom":3,"layout":{"line-cap":"round","line-join":"round"},"paint":{"line-color":"#c7a96b","line-width":{"stops":[[5,0.5],[12,3],[15,7]]}}},
                {"id":"boundaries","type":"line","source":"sukasari","source-layer":"boundaries","paint":{"line-color":"#9a9a9a","line-width":1}},
                {"id":"roads-label","type":"symbol","source":"sukasari","source-layer":"roads","minzoom":12,"layout":{"text-field":"{name}","text-size":10,"text-font":["Noto Sans Regular"],"symbol-placement":"line"},"paint":{"text-color":"#4d4d4d","text-halo-color":"#ffffff","text-halo-width":1}},
                {"id":"place-label","type":"symbol","source":"sukasari","source-layer":"places","layout":{"text-field":"{name}","text-size":{"stops":[[4,10],[12,14],[15,16]]},"text-font":["Noto Sans Regular"]},"paint":{"text-color":"#333333","text-halo-color":"#ffffff","text-halo-width":1}},
                {"id":"poi-label","type":"symbol","source":"sukasari","source-layer":"pois","minzoom":12,"layout":{"text-field":"{name}","text-size":11,"text-font":["Noto Sans Regular"]},"paint":{"text-color":"#7a4e2d","text-halo-color":"#ffffff","text-halo-width":1}}
              ]
            }
        """.trimIndent()
    }

    private fun switchMapStyle() {
        currentStyleIndex = (currentStyleIndex + 1) % availableStyles.size
        val nextStyle = availableStyles[currentStyleIndex]
        loadStyle(nextStyle)
        Toast.makeText(this, "Layer diganti ke: ${nextStyle.name}", Toast.LENGTH_SHORT).show()
    }

    private fun onMapClicked(point: LatLng) {
        currentMarker?.let { mapLibreMap?.removeMarker(it) }

        val marker = mapLibreMap?.addMarker(
            MarkerOptions()
                .position(point)
                .title("Titik Terpilih")
                .snippet("Lat: %.5f, Lng: %.5f".format(point.latitude, point.longitude))
        )
        currentMarker = marker

        tvCoordinates.text = "Lat: %.5f | Lng: %.5f".format(point.latitude, point.longitude)
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun enableUserLocation() {
        if (hasLocationPermission()) {
            mapLibreMap?.getStyle { style ->
                activateLocation(style)
            }
        } else {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ),
                PERMISSION_REQUEST_LOCATION
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun activateLocation(style: Style) {
        try {
            val map = mapLibreMap ?: return
            locationComponent = map.locationComponent
            val activationOptions = LocationComponentActivationOptions.builder(this, style)
                .useDefaultLocationEngine(true)
                .build()

            locationComponent?.activateLocationComponent(activationOptions)
            locationComponent?.isLocationComponentEnabled = true
            locationComponent?.cameraMode = CameraMode.TRACKING
            locationComponent?.renderMode = RenderMode.COMPASS

            locationComponent?.lastKnownLocation?.let { loc ->
                val userLatLng = LatLng(loc.latitude, loc.longitude)
                map.animateCamera(CameraUpdateFactory.newLatLngZoom(userLatLng, 14.0))
                tvCoordinates.text = "Lokasi Saya: %.5f, %.5f".format(loc.latitude, loc.longitude)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_LOCATION) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                mapLibreMap?.getStyle { activateLocation(it) }
            } else {
                Toast.makeText(this, getString(R.string.permission_required), Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
    }

    override fun onStop() {
        super.onStop()
        mapView.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    override fun onDestroy() {
        super.onDestroy()
        pmTilesServer?.stop()
        pmTilesServer = null
        pmTilesFile?.close()
        pmTilesFile = null
        mapView.onDestroy()
    }
}
