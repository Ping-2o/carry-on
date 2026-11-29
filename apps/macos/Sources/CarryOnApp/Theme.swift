/*
 * Theme.swift — shared motion spring helper honoring Reduce Motion.
 */

import SwiftUI

/// Spring animation used across Relay Studio transitions; Reduce Motion skips it.
func carryonSpring(reduceMotion: Bool) -> Animation? {
    reduceMotion ? nil : .spring(response: 0.34, dampingFraction: 0.80)
}
