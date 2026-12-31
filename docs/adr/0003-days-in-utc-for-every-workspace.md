# Days in UTC for every Workspace

Daily rollups fix the boundary of a Day when they are written, so changing the time zone later means rebuilding them. We use UTC for every Workspace, with Weeks from Monday to Sunday, instead of a configurable time zone per Workspace. The cost is that evening activity in Mexico is counted on the following Day; the dashboard labels its dates as UTC.
