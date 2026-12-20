package tn.dawri.poste.ui.common.map;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.R;
import tn.dawri.poste.domain.model.BranchDisplayItem;
import tn.dawri.poste.domain.model.ServiceStatus;

/**
 * OSMDroid (OpenStreetMap) implementation — 100% free, no API key, no billing.
 * Applies a subtle dark-mode ColorMatrix filter so map tiles match #12132B dark canvas.
 */
public class OsmMapViewController implements MapViewController {
    private MapView mapView;
    private final List<Marker> branchMarkers = new ArrayList<>();
    private Marker userMarker;
    private Marker pickerMarker;
    private MapEventsOverlay pickerOverlay;

    @Override
    public void attach(View view) {
        if (!(view instanceof MapView)) {
            throw new IllegalArgumentException("Expected org.osmdroid.views.MapView");
        }
        this.mapView = (MapView) view;
        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.setBuiltInZoomControls(false);
        mapView.getController().setZoom(12.0);
        mapView.getController().setCenter(new GeoPoint(36.8190, 10.1815)); // Greater Tunis default

        applyDarkModeFilterIfNeeded(mapView.getContext());
    }

    private void applyDarkModeFilterIfNeeded(Context context) {
        int nightMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (nightMode == Configuration.UI_MODE_NIGHT_YES) {
            ColorMatrix invert = new ColorMatrix(new float[]{
                    -0.85f, 0, 0, 0, 220,
                    0, -0.85f, 0, 0, 225,
                    0, 0, -0.78f, 0, 240,
                    0, 0, 0, 1, 0
            });
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(new ColorMatrixColorFilter(invert));
        } else {
            mapView.getOverlayManager().getTilesOverlay().setColorFilter(null);
        }
    }

    @Override
    public void onResume() {
        if (mapView != null) {
            mapView.onResume();
        }
    }

    @Override
    public void onPause() {
        if (mapView != null) {
            mapView.onPause();
        }
    }

    @Override
    public void centerOn(double lat, double lng, double zoom) {
        if (mapView == null) {
            return;
        }
        mapView.getController().setZoom(zoom);
        mapView.getController().animateTo(new GeoPoint(lat, lng));
    }

    @Override
    public void showBranches(List<BranchDisplayItem> items, OnBranchMarkerClickListener listener) {
        if (mapView == null) {
            return;
        }
        for (Marker m : branchMarkers) {
            mapView.getOverlays().remove(m);
        }
        branchMarkers.clear();

        Context ctx = mapView.getContext();
        for (BranchDisplayItem item : items) {
            Marker marker = new Marker(mapView);
            marker.setPosition(new GeoPoint(item.branch.lat, item.branch.lng));
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            marker.setTitle(item.branch.name);
            marker.setSnippet(item.queueWaitMinutes + " min wait");
            marker.setIcon(tintedPin(ctx, item.effectiveStatus));
            marker.setOnMarkerClickListener((m, mv) -> {
                if (listener != null) {
                    listener.onMarkerClick(item);
                }
                return true;
            });
            mapView.getOverlays().add(marker);
            branchMarkers.add(marker);
        }
        mapView.invalidate();
    }

    @Override
    public void showUserLocation(double lat, double lng) {
        if (mapView == null) {
            return;
        }
        if (userMarker == null) {
            userMarker = new Marker(mapView);
            userMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER);
            userMarker.setTitle("You");
            Drawable dot = ContextCompat.getDrawable(mapView.getContext(), R.drawable.ic_user_dot);
            if (dot != null) {
                userMarker.setIcon(dot);
            }
            mapView.getOverlays().add(userMarker);
        }
        userMarker.setPosition(new GeoPoint(lat, lng));
        mapView.invalidate();
    }

    @Override
    public void enablePinPicker(double initialLat, double initialLng, OnMapPickListener listener) {
        if (mapView == null) {
            return;
        }
        if (pickerOverlay != null) {
            mapView.getOverlays().remove(pickerOverlay);
        }
        setPickedPin(initialLat, initialLng);
        centerOn(initialLat, initialLng, 14.5);

        pickerOverlay = new MapEventsOverlay(new MapEventsReceiver() {
            @Override
            public boolean singleTapConfirmedHelper(GeoPoint p) {
                setPickedPin(p.getLatitude(), p.getLongitude());
                if (listener != null) {
                    listener.onLocationPicked(p.getLatitude(), p.getLongitude());
                }
                return true;
            }

            @Override
            public boolean longPressHelper(GeoPoint p) {
                return false;
            }
        });
        mapView.getOverlays().add(0, pickerOverlay);
    }

    @Override
    public void setPickedPin(double lat, double lng) {
        if (mapView == null) {
            return;
        }
        if (pickerMarker == null) {
            pickerMarker = new Marker(mapView);
            pickerMarker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            pickerMarker.setTitle("Selected pin");
            Drawable icon = ContextCompat.getDrawable(mapView.getContext(), R.drawable.ic_nav_branches);
            if (icon != null) {
                Drawable mutated = icon.mutate();
                mutated.setColorFilter(new PorterDuffColorFilter(
                        ContextCompat.getColor(mapView.getContext(), R.color.dawri_indigo),
                        PorterDuff.Mode.SRC_IN
                ));
                pickerMarker.setIcon(mutated);
            }
            mapView.getOverlays().add(pickerMarker);
        }
        pickerMarker.setPosition(new GeoPoint(lat, lng));
        mapView.invalidate();
    }

    private Drawable tintedPin(Context ctx, ServiceStatus status) {
        Drawable base = ContextCompat.getDrawable(ctx, R.drawable.ic_map_pin);
        if (base == null) {
            return ContextCompat.getDrawable(ctx, R.drawable.ic_nav_branches);
        }
        Drawable pin = base.mutate().getConstantState() != null
                ? base.getConstantState().newDrawable().mutate()
                : base.mutate();
        int color;
        switch (status) {
            case AVAILABLE:
                color = ContextCompat.getColor(ctx, R.color.status_available);
                break;
            case LIMITED:
                color = ContextCompat.getColor(ctx, R.color.status_limited);
                break;
            case UNAVAILABLE:
                color = ContextCompat.getColor(ctx, R.color.status_unavailable);
                break;
            default:
                color = Color.parseColor("#8B93A7");
                break;
        }
        pin.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        return pin;
    }
}
