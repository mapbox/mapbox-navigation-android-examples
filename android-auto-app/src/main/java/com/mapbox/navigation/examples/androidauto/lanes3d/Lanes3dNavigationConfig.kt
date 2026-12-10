package com.mapbox.navigation.examples.androidauto.lanes3d

/**
 * Navigator configuration for HD Lite (3D lanes) map matching, taken from the
 * Coordination guide:
 * https://docs.mapbox.com/android/navigation/guides/advanced/coordination/
 */
internal object Lanes3dNavigationConfig {

    const val HD_LITE_CUSTOM_CONFIG = """
{
  "navigation": {
    "hd": {
      "enabled": true,
      "mapMatcher": {
        "emissionCost": {
          "camera": {
            "enableLanesComparison": false,
            "enableRoadMarkingsComparison": false
          }
        }
      },
      "offRoad": {
        "transitionPointOffRoadDetector": {
          "percentAlongMultiplier": 1.5
        }
      },
      "route": {
        "adaptableCandidateFinder": {
          "mediumRoadClassFilter": {
            "headingTolerance": 55.0
          }
        },
        "alternatives": {
          "adaptableCandidateFinder": {
            "mediumRoadClassFilter": {
              "headingTolerance": 55.0
            }
          },
          "routeLaneGuidance": {
            "maxForwardDistance": 2000
          },
          "viterbiRouteMatcher": {
            "lookAheadInAdvance": 2500
          }
        },
        "routeLaneGuidance": {
          "maxForwardDistance": 2000
        },
        "viterbiRouteMatcher": {
          "lookAheadInAdvance": 2500
        }
      }
    }
  }
}
"""
}
