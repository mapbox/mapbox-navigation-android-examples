package com.mapbox.navigation.examples.androidauto.lanes3d

/**
 * Navigator configuration for HD Full (3D lanes) map matching, taken from the
 * Coordination HD Full guide:
 * https://docs.mapbox.com/android/navigation/guides/advanced/coordination-hd-full/
 *
 * Values are vehicle specific. Contact Mapbox to tune them for production.
 */
internal object Lanes3dNavigationConfig {

    const val HD_FULL_CUSTOM_CONFIG = """
{
  "navigation": {
    "headingPolicy": {
      "mode": 1,
      "speedDiffThresholdMps": 10
    },
    "deadReckoningDetector": {
      "deadReckoningDetectorType": 1,
      "garminConfig": {
        "goodSignalAccuracyThreshold": 10
      }
    },
    "hd": {
      "enabled": true,
      "mapMatcher": {
        "emissionCost": {
          "camera": {
            "mode": 0,
            "localizedModeConfig": {
              "laneIndexPenalty": 5,
              "sideLanesPenalty": 5,
              "middleLanesIndexPenalty": 2
            }
          }
        },
        "cameraInputProcessor": {
          "processRawData": false
        }
      }
    }
  }
}
"""
}
