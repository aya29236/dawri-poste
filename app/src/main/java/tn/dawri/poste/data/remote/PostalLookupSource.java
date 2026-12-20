package tn.dawri.poste.data.remote;

import java.util.List;

import tn.dawri.poste.core.AppResult;

public interface PostalLookupSource {
    final class PostalMatch {
        public final String postalCode;
        public final String governorate;
        public final String locality;
        public final double lat;
        public final double lng;
        public final String source;

        public PostalMatch(String postalCode, String governorate, String locality,
                           double lat, double lng, String source) {
            this.postalCode = postalCode;
            this.governorate = governorate;
            this.locality = locality;
            this.lat = lat;
            this.lng = lng;
            this.source = source;
        }

        public String displayLabel() {
            return postalCode + " — " + locality + " (" + governorate + ")";
        }
    }

    AppResult<List<PostalMatch>> lookup(String query);
}
