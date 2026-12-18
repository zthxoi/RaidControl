package ru.checkraid.app.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import kotlinx.coroutines.delay

import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.Icon
import org.maplibre.android.annotations.IconFactory
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView

import ru.checkraid.app.R
import ru.checkraid.app.data.local.entity.Raid
import ru.checkraid.app.data.remote.RaidCoordinates
import ru.checkraid.app.data.remote.RaidGeocoder
import ru.checkraid.app.ui.viewmodel.RaidViewModel

import java.util.Locale

private const val MAP_STYLE_URL =
    "https://tiles.openfreemap.org/styles/liberty"

private data class LocatedRaid(
    val raid: Raid,
    val coordinates: RaidCoordinates
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(
    viewModel: RaidViewModel,
    onRaidClick: (Long) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycle = lifecycleOwner.lifecycle

    val raids by viewModel.raids.collectAsStateWithLifecycle()
    val settings by viewModel.userSettings.collectAsStateWithLifecycle()

    var locatedRaids by remember {
        mutableStateOf<List<LocatedRaid>>(emptyList())
    }

    var isLoading by remember {
        mutableStateOf(false)
    }

    var selectedRaid by remember {
        mutableStateOf<Raid?>(null)
    }

    var mapLibreMap by remember {
        mutableStateOf<MapLibreMap?>(null)
    }

    val markerToRaid = remember {
        mutableMapOf<Long, Raid>()
    }

    val mapView = remember {
        MapLibre.getInstance(context.applicationContext)

        MapView(context).apply {
            onCreate(null)
        }
    }

    // Получаем координаты рейдов по адресам.
    LaunchedEffect(raids, settings.defaultCity) {
        isLoading = true
        selectedRaid = null

        val result = mutableListOf<LocatedRaid>()

        raids.forEachIndexed { index, raid ->

            val address = raid.address.trim()
            val city = settings.defaultCity.trim()

            if (address.isNotBlank()) {

                // Сравниваем без учёта регистра и различий е/ё.
                val normalizedAddress = address
                    .lowercase(Locale.ROOT)
                    .replace('ё', 'е')

                val normalizedCity = city
                    .lowercase(Locale.ROOT)
                    .replace('ё', 'е')

                // Не добавляем город повторно.
                val queryAddress = if (
                    city.isNotBlank() &&
                    !normalizedAddress.contains(normalizedCity)
                ) {
                    "$address, $city"
                } else {
                    address
                }

                val coordinates = RaidGeocoder.findCoordinates(
                    context = context,
                    address = queryAddress
                )

                if (coordinates != null) {
                    result.add(
                        LocatedRaid(
                            raid = raid,
                            coordinates = coordinates
                        )
                    )
                }
            }

            // Ограничиваем частоту запросов.
            if (index < raids.lastIndex) {
                delay(1000)
            }
        }

        locatedRaids = result
        isLoading = false
    }

    // Жизненный цикл карты.
    DisposableEffect(mapView, lifecycleOwner) {
        var started = false
        var resumed = false

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (!started) {
                        mapView.onStart()
                        started = true
                    }
                }

                Lifecycle.Event.ON_RESUME -> {
                    if (!started) {
                        mapView.onStart()
                        started = true
                    }

                    if (!resumed) {
                        mapView.onResume()
                        resumed = true
                    }
                }

                Lifecycle.Event.ON_PAUSE -> {
                    if (resumed) {
                        mapView.onPause()
                        resumed = false
                    }
                }

                Lifecycle.Event.ON_STOP -> {
                    if (resumed) {
                        mapView.onPause()
                        resumed = false
                    }

                    if (started) {
                        mapView.onStop()
                        started = false
                    }
                }

                else -> Unit
            }
        }

        lifecycle.addObserver(observer)

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            mapView.onStart()
            started = true
        }

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            mapView.onResume()
            resumed = true
        }

        mapView.getMapAsync { map ->
            map.setStyle(MAP_STYLE_URL) {
                map.uiSettings.isCompassEnabled = true
                map.uiSettings.isAttributionEnabled = true

                map.cameraPosition = CameraPosition.Builder()
                    .target(LatLng(20.0, 0.0))
                    .zoom(1.7)
                    .build()

                map.setOnMarkerClickListener { marker ->
                    selectedRaid = markerToRaid[marker.id]
                    selectedRaid != null
                }

                mapLibreMap = map
            }
        }

        onDispose {
            lifecycle.removeObserver(observer)

            if (resumed) mapView.onPause()
            if (started) mapView.onStop()

            mapView.onDestroy()
            mapLibreMap = null
        }
    }

    // Создаём маркеры после определения координат.
    LaunchedEffect(mapLibreMap, locatedRaids) {
        val map = mapLibreMap ?: return@LaunchedEffect

        map.removeAnnotations()
        markerToRaid.clear()

        val iconFactory = IconFactory.getInstance(context)

        val icons = mapOf(
            Raid.RESULT_PLANNED to createMarkerIcon(
                iconFactory,
                Color(0xFF1976D2)
            ),

            Raid.RESULT_SUCCESS to createMarkerIcon(
                iconFactory,
                Color(0xFF2E7D32)
            ),

            Raid.RESULT_FAILED to createMarkerIcon(
                iconFactory,
                Color(0xFFD32F2F)
            )
        )

        locatedRaids.forEach { item ->
            val raid = item.raid

            val point = LatLng(
                item.coordinates.latitude,
                item.coordinates.longitude
            )

            val marker = map.addMarker(
                MarkerOptions()
                    .position(point)
                    .title(raid.shopName)
                    .snippet(raid.address)
                    .icon(
                        icons[raid.result]
                            ?: icons.getValue(Raid.RESULT_PLANNED)
                    )
            )

            markerToRaid[marker.id] = raid
        }

        // Автоматически приближаем карту к рейдам.
        when (locatedRaids.size) {
            1 -> {
                val point = locatedRaids.first().coordinates

                map.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(
                        LatLng(
                            point.latitude,
                            point.longitude
                        ),
                        13.0
                    )
                )
            }

            in 2..Int.MAX_VALUE -> {
                val boundsBuilder = LatLngBounds.Builder()

                locatedRaids.forEach {
                    boundsBuilder.include(
                        LatLng(
                            it.coordinates.latitude,
                            it.coordinates.longitude
                        )
                    )
                }

                map.animateCamera(
                    CameraUpdateFactory.newLatLngBounds(
                        boundsBuilder.build(),
                        100
                    )
                )
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(R.string.title_map))
                }
            )
        }
    ) { innerPadding ->

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {

            AndroidView(
                factory = { mapView },
                modifier = Modifier.fillMaxSize()
            )

            // Индикатор загрузки координат.
            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                )
            }

            // Количество найденных рейдов.
            if (raids.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp
                ) {
                    Text(
                        text = stringResource(
                            R.string.map_locations_count,
                            locatedRaids.size,
                            raids.size
                        ),
                        modifier = Modifier.padding(
                            horizontal = 14.dp,
                            vertical = 10.dp
                        ),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Нет рейдов.
            if (raids.isEmpty() && !isLoading) {
                Card(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.map_empty),
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }

            // Рейды есть, но координаты не найдены.
            if (
                raids.isNotEmpty() &&
                locatedRaids.isEmpty() &&
                !isLoading
            ) {
                Card(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Text(
                        text = stringResource(R.string.map_unlocated),
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }

            // Карточка выбранного рейда.
            selectedRaid?.let { raid ->

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),

                    elevation = CardDefaults.cardElevation(
                        defaultElevation = 8.dp
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = raid.shopName,
                            style = MaterialTheme.typography.titleLarge
                        )

                        Text(
                            text = raid.address,
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            text = raid.date,
                            style = MaterialTheme.typography.bodySmall
                        )

                        val status = when (raid.result) {
                            Raid.RESULT_SUCCESS ->
                                stringResource(R.string.status_success)

                            Raid.RESULT_FAILED ->
                                stringResource(R.string.status_failed)

                            else ->
                                stringResource(R.string.status_planned)
                        }

                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelLarge
                        )

                        Button(
                            onClick = {
                                onRaidClick(raid.id)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                stringResource(R.string.map_open_raid)
                            )
                        }

                        TextButton(
                            onClick = {
                                selectedRaid = null
                            },
                            modifier = Modifier.align(Alignment.End)
                        ) {
                            Text(
                                stringResource(R.string.action_cancel)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun createMarkerIcon(
    iconFactory: IconFactory,
    color: Color
): Icon {
    val size = 56

    val bitmap = Bitmap.createBitmap(
        size,
        size,
        Bitmap.Config.ARGB_8888
    )

    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    paint.color = android.graphics.Color.WHITE
    canvas.drawCircle(28f, 28f, 22f, paint)

    paint.color = color.toArgb()
    canvas.drawCircle(28f, 28f, 16f, paint)

    return iconFactory.fromBitmap(bitmap)
}