// PathTrace Cloud Analytics Rollup (Vercel Node.js Fluid Compute, bom1 Mumbai)
// Zero service_role keys: forwards the caller's Supabase JWT so Postgres RLS stays enforced.

type SessionRow = {
  id: string;
  start_time_utc_ms: number;
  end_time_utc_ms: number | null;
  total_distance_meters: number;
  moving_duration_ms: number;
  stopped_duration_ms: number;
  max_speed_mps: number;
  point_count: number;
  cached_hit_count: number;
};

type PlaceRow = {
  id: string;
  name: string;
  center_lat: number;
  center_lon: number;
  radius_meters: number;
};

type StayRow = {
  id: string;
  place_id: string | null;
  center_lat: number;
  center_lon: number;
  arrived_at_utc_ms: number;
  departed_at_utc_ms: number;
  duration_ms: number;
};

function dhakaDateKey(epochMs: number): string {
  // Asia/Dhaka is UTC+06:00 with no DST.
  const shifted = new Date(epochMs + 6 * 3600 * 1000);
  return shifted.toISOString().slice(0, 10);
}

async function fetchSupabase<T>(
  baseUrl: string,
  publishableKey: string,
  authHeader: string,
  path: string
): Promise<T[]> {
  const res = await fetch(`${baseUrl}/rest/v1/${path}`, {
    headers: {
      apikey: publishableKey,
      Authorization: authHeader,
      Accept: "application/json",
    },
  });
  if (!res.ok) {
    const body = await res.text();
    throw new Error(`Supabase ${res.status}: ${body.slice(0, 200)}`);
  }
  return (await res.json()) as T[];
}

export async function GET(request: Request): Promise<Response> {
  const supabaseUrl = (process.env.SUPABASE_URL || "").replace(/\/+$/, "");
  const publishableKey = process.env.SUPABASE_PUBLISHABLE_KEY || "";
  if (!supabaseUrl || !publishableKey) {
    return Response.json(
      { error: "Server missing SUPABASE_URL or SUPABASE_PUBLISHABLE_KEY" },
      { status: 500 }
    );
  }

  const authHeader = request.headers.get("authorization") || "";
  if (!authHeader.toLowerCase().startsWith("bearer ")) {
    return Response.json(
      { error: "Missing Supabase Bearer token" },
      { status: 401 }
    );
  }

  try {
    const url = new URL(request.url);
    const days = Math.min(Math.max(Number(url.searchParams.get("days") || "30"), 1), 365);
    const cutoffMs = Date.now() - days * 86_400_000;

    const [sessions, places, stays] = await Promise.all([
      fetchSupabase<SessionRow>(
        supabaseUrl,
        publishableKey,
        authHeader,
        "tracking_sessions?select=id,start_time_utc_ms,end_time_utc_ms,total_distance_meters,moving_duration_ms,stopped_duration_ms,max_speed_mps,point_count,cached_hit_count&order=start_time_utc_ms.desc&limit=2000"
      ),
      fetchSupabase<PlaceRow>(
        supabaseUrl,
        publishableKey,
        authHeader,
        "saved_places?select=id,name,center_lat,center_lon,radius_meters"
      ),
      fetchSupabase<StayRow>(
        supabaseUrl,
        publishableKey,
        authHeader,
        "stay_episodes?select=id,place_id,center_lat,center_lon,arrived_at_utc_ms,departed_at_utc_ms,duration_ms&order=arrived_at_utc_ms.desc&limit=5000"
      ),
    ]);

    const placeMap = new Map(places.map((p) => [p.id, p]));

    let totalDistanceMeters = 0;
    let totalMovingMs = 0;
    let totalStoppedMs = 0;
    let totalPoints = 0;
    let totalCachedHits = 0;
    let maxSpeedMps = 0;

    const dailyMap = new Map<
      string,
      {
        date: string;
        distanceMeters: number;
        movingDurationMs: number;
        stoppedDurationMs: number;
        trips: number;
      }
    >();

    for (const s of sessions) {
      totalDistanceMeters += Number(s.total_distance_meters || 0);
      totalMovingMs += Number(s.moving_duration_ms || 0);
      totalStoppedMs += Number(s.stopped_duration_ms || 0);
      totalPoints += Number(s.point_count || 0);
      totalCachedHits += Number(s.cached_hit_count || 0);
      if (Number(s.max_speed_mps || 0) > maxSpeedMps) {
        maxSpeedMps = Number(s.max_speed_mps);
      }

      if (s.start_time_utc_ms >= cutoffMs) {
        const key = dhakaDateKey(s.start_time_utc_ms);
        const cur = dailyMap.get(key) || {
          date: key,
          distanceMeters: 0,
          movingDurationMs: 0,
          stoppedDurationMs: 0,
          trips: 0,
        };
        cur.distanceMeters += Number(s.total_distance_meters || 0);
        cur.movingDurationMs += Number(s.moving_duration_ms || 0);
        cur.stoppedDurationMs += Number(s.stopped_duration_ms || 0);
        cur.trips += 1;
        dailyMap.set(key, cur);
      }
    }

    const placeRollup = new Map<
      string,
      { name: string; lat: number; lon: number; visits: number; totalStayMs: number }
    >();

    let staysTotalMs = 0;
    for (const st of stays) {
      const dur = Math.max(0, Number(st.duration_ms || st.departed_at_utc_ms - st.arrived_at_utc_ms));
      staysTotalMs += dur;
      const named = st.place_id ? placeMap.get(st.place_id) : undefined;
      const key = named
        ? named.id
        : `${st.center_lat.toFixed(3)},${st.center_lon.toFixed(3)}`;
      const cur = placeRollup.get(key) || {
        name: named ? named.name : `Area (${st.center_lat.toFixed(3)}, ${st.center_lon.toFixed(3)})`,
        lat: named ? named.center_lat : st.center_lat,
        lon: named ? named.center_lon : st.center_lon,
        visits: 0,
        totalStayMs: 0,
      };
      cur.visits += 1;
      cur.totalStayMs += dur;
      placeRollup.set(key, cur);
    }

    const topPlaces = Array.from(placeRollup.values())
      .sort((a, b) => b.totalStayMs - a.totalStayMs)
      .slice(0, 10);

    const daily = Array.from(dailyMap.values()).sort((a, b) =>
      a.date.localeCompare(b.date)
    );

    const avgMovingSpeedMps =
      totalMovingMs >= 1000 ? totalDistanceMeters / (totalMovingMs / 1000) : 0;

    return Response.json(
      {
        computedOn: "vercel-bom1",
        generatedAt: new Date().toISOString(),
        windowDays: days,
        allTime: {
          trips: sessions.length,
          totalDistanceMeters,
          totalMovingMs,
          totalStoppedMs: Math.max(totalStoppedMs, staysTotalMs),
          avgMovingSpeedMps,
          maxSpeedMps,
          totalPoints,
          totalCachedHits,
        },
        daily,
        topPlaces,
      },
      {
        status: 200,
        headers: {
          "Cache-Control": "private, max-age=30",
        },
      }
    );
  } catch (err) {
    const message = err instanceof Error ? err.message : "Analytics rollup failed";
    return Response.json({ error: message }, { status: 502 });
  }
}
