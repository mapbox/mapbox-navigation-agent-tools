import CoreLocation
import Foundation

/// A change to the map camera that a voice tool asks for. Each one matches an Android `nav_sdk_*` camera tool.
nonisolated enum MapCameraCommand: Sendable, Equatable {
    case zoomIn
    case zoomOut
    case recenter
    case routeOverview
}

/// The app's own voice tools for the navigation map, named and described as the Android sample's `nav_sdk_*` tools are.
@MainActor
enum NavigationTools {
    /// Camera tools that run `perform` on the main actor. Each one takes no arguments.
    static func tools(
        perform: @escaping @MainActor @Sendable (MapCameraCommand) -> VoiceToolOutcome
    ) -> [VoiceTool] {
        [
            camera(
                name: "nav_sdk_zoom_in",
                description: "Zoom the navigation map camera in by one step.",
                command: .zoomIn,
                perform: perform
            ),
            camera(
                name: "nav_sdk_zoom_out",
                description: "Zoom the navigation map camera out by one step.",
                command: .zoomOut,
                perform: perform
            ),
            camera(
                name: "nav_sdk_recenter_camera",
                description: "Recenter the navigation map camera to follow the current location.",
                command: .recenter,
                perform: perform
            ),
            camera(
                name: "nav_sdk_route_overview_camera",
                description: """
                    Set the navigation map camera to show a full overview of the route, from the current \
                    location to the destination. Use it for whole-route or trip requests.
                    """,
                command: .routeOverview,
                perform: perform
            ),
        ]
    }

    /// Decides how the route overview camera tool moves the map.
    ///
    /// The Navigation SDK computes its overview camera from guidance progress, which a route preview doesn't
    /// have, so during a preview this fits the previewed route's shape instead of setting the overview state.
    /// - Parameters:
    ///   - isGuiding: Whether turn-by-turn guidance is active.
    ///   - previewShape: The previewed route's coordinates, or nil when no route is being previewed.
    ///   - showGuidanceOverview: Switches the camera to the guidance overview.
    ///   - fit: Fits the coordinates in the visible map. Returns false when the camera couldn't be moved.
    static func routeOverview(
        isGuiding: Bool,
        previewShape: [CLLocationCoordinate2D]?,
        showGuidanceOverview: () -> Void,
        fit: ([CLLocationCoordinate2D]) -> Bool
    ) -> VoiceToolOutcome {
        if isGuiding {
            showGuidanceOverview()
        } else if let previewShape {
            guard fit(previewShape) else {
                return .failure("The route couldn't be shown on the map.")
            }
        } else {
            return .failure("No route is showing on the map.")
        }
        return VoiceToolOutcome(output: "Route overview camera set.")
    }

    private static func camera(
        name: String,
        description: String,
        command: MapCameraCommand,
        perform: @escaping @MainActor @Sendable (MapCameraCommand) -> VoiceToolOutcome
    ) -> VoiceTool {
        VoiceTool(
            name: name,
            description: description,
            parameters: ["type": "object", "properties": [String: Any]()],
            supportsConcurrentExecution: false
        ) { _ in
            await perform(command)
        }
    }
}

/// Something that can run a camera command on the navigation map.
@MainActor
protocol MapCameraHandling: AnyObject {
    func perform(_ command: MapCameraCommand) -> VoiceToolOutcome
}

/// Holds the map controller for the voice tools. The map representable fills it in when the controller is made.
@MainActor
final class MapCameraControl {
    weak var handler: MapCameraHandling?
}
