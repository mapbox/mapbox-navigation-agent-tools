import CoreLocation
import Testing
@testable import Example

@Test @MainActor func cameraToolsUseTheAndroidNames() {
    let tools = NavigationTools.tools { _ in .failure("unused") }

    #expect(tools.map(\.name) == [
        "nav_sdk_zoom_in",
        "nav_sdk_zoom_out",
        "nav_sdk_recenter_camera",
        "nav_sdk_route_overview_camera",
    ])
}

@Test @MainActor func cameraToolsTakeNoArguments() {
    for tool in NavigationTools.tools { _ in .failure("unused") } {
        #expect(tool.parameters["type"] as? String == "object")
        #expect((tool.parameters["properties"] as? [String: Any])?.isEmpty == true)
    }
}

@Test @MainActor func eachCameraToolRunsItsOwnCommand() async {
    var seen: [MapCameraCommand] = []
    let tools = NavigationTools.tools { command in
        seen.append(command)
        return VoiceToolOutcome(output: "ok")
    }

    for tool in tools {
        _ = await tool.run("{}")
    }

    #expect(seen == [.zoomIn, .zoomOut, .recenter, .routeOverview])
}

@Test @MainActor func aCameraToolReturnsWhatTheMapReports() async {
    let tools = NavigationTools.tools { _ in .failure("No route is showing on the map.") }
    let route = tools.first { $0.name == "nav_sdk_route_overview_camera" }!

    let outcome = await route.run("{}")

    #expect(outcome == .failure("No route is showing on the map."))
}

private let previewShape = [
    CLLocationCoordinate2D(latitude: 37.77, longitude: -122.42),
    CLLocationCoordinate2D(latitude: 37.80, longitude: -122.40),
]

@Test @MainActor func routeOverviewDuringGuidanceUsesTheGuidanceOverview() {
    var showedOverview = false
    var fitCalls = 0

    let outcome = NavigationTools.routeOverview(
        isGuiding: true,
        previewShape: nil,
        showGuidanceOverview: { showedOverview = true },
        fit: { _ in fitCalls += 1; return true }
    )

    #expect(outcome == VoiceToolOutcome(output: "Route overview camera set."))
    #expect(showedOverview)
    #expect(fitCalls == 0)
}

@Test @MainActor func routeOverviewDuringAPreviewFitsThePreviewedRoute() {
    var showedOverview = false
    var fitted: [CLLocationCoordinate2D] = []

    let outcome = NavigationTools.routeOverview(
        isGuiding: false,
        previewShape: previewShape,
        showGuidanceOverview: { showedOverview = true },
        fit: { fitted = $0; return true }
    )

    #expect(outcome == VoiceToolOutcome(output: "Route overview camera set."))
    #expect(!showedOverview)
    #expect(fitted.map(\.latitude) == previewShape.map(\.latitude))
    #expect(fitted.map(\.longitude) == previewShape.map(\.longitude))
}

@Test @MainActor func routeOverviewFailsWhenThePreviewCantBeFitted() {
    let outcome = NavigationTools.routeOverview(
        isGuiding: false,
        previewShape: previewShape,
        showGuidanceOverview: {},
        fit: { _ in false }
    )

    #expect(outcome == .failure("The route couldn't be shown on the map."))
}

@Test @MainActor func routeOverviewFailsWhenNoRouteIsShowing() {
    var fitCalls = 0

    let outcome = NavigationTools.routeOverview(
        isGuiding: false,
        previewShape: nil,
        showGuidanceOverview: {},
        fit: { _ in fitCalls += 1; return true }
    )

    #expect(outcome == .failure("No route is showing on the map."))
    #expect(fitCalls == 0)
}
