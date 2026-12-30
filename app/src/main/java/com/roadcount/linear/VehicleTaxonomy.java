package com.roadcount.linear;

import java.util.Arrays;
import java.util.List;

/** Detailed Indian classified-traffic taxonomy. Core classes follow IRC:9-2022. */
public final class VehicleTaxonomy {
    private VehicleTaxonomy() {}
    public static final String[] CLASSES = {
        "01 Two-wheeler",
        "02 Three-wheeler (passenger auto)",
        "03 Car / van / jeep",
        "04 Shared auto (4-wheeler)",
        "05 Bus (2-axle)",
        "06 Bus (3-axle)",
        "07 Mini-bus",
        "08 Ambulance / fire / funeral",
        "09 Truck (2-axle)",
        "10 Truck (3-axle rigid)",
        "11 Truck (4-axle rigid)",
        "12 Truck (5-axle rigid)",
        "13 Truck (5+ axle rigid)",
        "14 Truck (3-axle trailer)",
        "15 Truck (4-axle trailer)",
        "16 Truck (5-axle trailer)",
        "17 Truck (5+ axle trailer)",
        "18 HCM / EME",
        "19 LCV (4-tyre)",
        "20 LCV (6-tyre)",
        "21 LCV Type-3 / goods carrier auto",
        "22 Mini-LCV",
        "23 Tractor",
        "24 Tractor-trailer",
        "25 Cycle / bicycle",
        "26 Hand-drawn / animal-drawn cart",
        "27 Cycle rickshaw (supplementary class)",
        "99 Other / unclear / occluded"
    };

    public static String[] subtypes(int index) {
        switch(index) {
            case 0: return new String[]{"Motorcycle","Scooter","Moped","Electric two-wheeler","Motorised bicycle","Unspecified"};
            case 1: return new String[]{"Auto-rickshaw","Electric passenger rickshaw","Shared passenger auto (3W)","Unspecified"};
            case 2: return new String[]{"Hatchback","Sedan","SUV","MUV / MPV","Jeep","Passenger van","Taxi","Government / defence car","Unspecified"};
            case 3: return new String[]{"Four-wheeler shared passenger vehicle","Unspecified"};
            case 4: return new String[]{"Standard bus","City bus","Intercity / coach","School bus","Institutional bus","Unspecified"};
            case 5: return new String[]{"3-axle standard bus","3-axle coach","Unspecified"};
            case 6: return new String[]{"Mini-bus","Tempo traveller","Unspecified"};
            case 7: return new String[]{"Ambulance","Fire engine","Funeral vehicle","Unspecified"};
            case 8: return new String[]{"2-axle rigid goods truck","Unspecified"};
            case 9: return new String[]{"3-axle rigid truck","Unspecified"};
            case 10: return new String[]{"4-axle rigid truck","Unspecified"};
            case 11: return new String[]{"5-axle rigid truck","Unspecified"};
            case 12: return new String[]{"Rigid truck with more than 5 axles","Unspecified"};
            case 13: return new String[]{"3-axle trailer / articulated combination","Unspecified"};
            case 14: return new String[]{"4-axle trailer / articulated combination","Unspecified"};
            case 15: return new String[]{"5-axle trailer / articulated combination","Unspecified"};
            case 16: return new String[]{"More than 5-axle trailer / articulated combination","Unspecified"};
            case 17: return new String[]{"Excavator","Backhoe loader","Wheel loader","Bulldozer","Motor grader","Road roller","Paver","Mobile crane","Other HCM / EME"};
            case 18: return new String[]{"4-tyre LCV","Pickup / utility pickup","Unspecified"};
            case 19: return new String[]{"6-tyre LCV","Unspecified"};
            case 20: return new String[]{"Goods carrier auto","3-wheeler cargo carrier","Unspecified"};
            case 21: return new String[]{"Mini-LCV","Small goods van","Compact pickup","Unspecified"};
            case 22: return new String[]{"Agricultural tractor","Industrial tractor","Unspecified"};
            case 23: return new String[]{"Tractor with one trailer","Tractor with multiple trailers","Unspecified"};
            case 24: return new String[]{"Bicycle","Electric-assisted cycle","Unspecified"};
            case 25: return new String[]{"Hand cart","Bullock cart","Horse-drawn cart","Other animal-drawn cart"};
            case 26: return new String[]{"Passenger cycle rickshaw","Cargo cycle rickshaw"};
            default: return new String[]{"Other / unclassified","Partially occluded","Unclear"};
        }
    }

    public static String coarseSuggestion(String detectorLabel) {
        if(detectorLabel==null)return CLASSES[27];
        switch(detectorLabel.toLowerCase(java.util.Locale.US)) {
            case "motorcycle": case "2w": return CLASSES[0];
            case "car": case "van": return CLASSES[2];
            case "bus": return CLASSES[4];
            case "truck": return CLASSES[8];
            case "bicycle": case "cycle": return CLASSES[24];
            default: return CLASSES[27];
        }
    }

    public static String[] attributeChoices() {
        return new String[]{"EV status: unknown","Electric vehicle: yes","Electric vehicle: no",
            "Use: private","Use: taxi","Use: government / defence","Use: institutional / public",
            "Ownership / use: unknown","Toll exempt: yes (visually verified)","Toll exempt: no / not identified"};
    }
}
