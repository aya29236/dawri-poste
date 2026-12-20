package tn.dawri.poste.ui.common.map;

import android.view.View;

import java.util.List;

import tn.dawri.poste.domain.model.BranchDisplayItem;

/**
 * Provider-agnostic map interface so OSMDroid stays isolated from Fragments.
 */
public interface MapViewController {
    interface OnBranchMarkerClickListener {
        void onMarkerClick(BranchDisplayItem item);
    }

    interface OnMapPickListener {
        void onLocationPicked(double lat, double lng);
    }

    void attach(View mapView);

    void onResume();

    void onPause();

    void centerOn(double lat, double lng, double zoom);

    void showBranches(List<BranchDisplayItem> items, OnBranchMarkerClickListener listener);

    void showUserLocation(double lat, double lng);

    void enablePinPicker(double initialLat, double initialLng, OnMapPickListener listener);

    void setPickedPin(double lat, double lng);
}
