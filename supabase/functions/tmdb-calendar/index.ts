import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

type Movie = {
  id: number;
  title: string;
  original_title: string;
  overview: string;
  poster_path: string | null;
  backdrop_path: string | null;
  release_date: string;
  original_language: string;
  genre_ids: number[];
  vote_average: number;
  vote_count: number;
};

const tmdbCache = new Map<string,{until:number,payload:unknown}>();
async function cachedTmdbFetch(url:string,init?:RequestInit):Promise<Response>{
 const parsed=new URL(url);parsed.searchParams.delete("api_key");
 const cacheKey=parsed.toString();
 const saved=tmdbCache.get(cacheKey);
 if(saved && saved.until>Date.now())return new Response(JSON.stringify(saved.payload),{headers:{"Content-Type":"application/json"}});
 const response=await fetch(url,{...init,signal:AbortSignal.timeout(12000)});
 if(response.ok){try{const payload=await response.clone().json();if(tmdbCache.size>=128){const oldest=tmdbCache.keys().next().value;if(oldest!==undefined)tmdbCache.delete(oldest)}tmdbCache.set(cacheKey,{until:Date.now()+300000,payload});}catch(_){}}
 return response;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "Method not allowed." }, 405);

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader) return json({ error: "Sign in to load India theatrical releases." }, 401);

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_ANON_KEY")!,
      {
        global: { headers: { Authorization: authHeader } },
        auth: { persistSession: false, autoRefreshToken: false },
      },
    );

    const { data: userData, error: userError } = await supabase.auth.getUser();
    if (userError || !userData.user) {
      return json({ error: "Your session has expired. Sign in again." }, 401);
    }

    const { data: settings, error: settingsError } = await supabase
      .from("tmdb_settings")
      .select("api_key")
      .eq("user_id", userData.user.id)
      .maybeSingle();

    if (settingsError) return json({ error: "Could not load TMDB settings." }, 500);
    const personalKey = String(settings?.api_key || "").trim();
    const sharedKey = String(Deno.env.get("TMDB_API_KEY") || "").trim();
    const selectedKey = personalKey || sharedKey;
    if (!selectedKey) return json({ error: "Movie services are not configured yet. Contact the app administrator or use a personal key in Advanced settings." }, 503);
    const server = createClient(Deno.env.get("SUPABASE_URL")!, Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!, {auth:{persistSession:false,autoRefreshToken:false}});
    const quota = await server.rpc("dct_tmdb_allow", {p_user:userData.user.id,p_cost:5});
    if (quota.error) return json({error:"Movie service temporarily unavailable."},503);
    if (quota.data !== true) return json({error:"Too many movie requests. Please try again later."},429);

    const body = await req.json().catch(() => ({}));
    const isDate = (value: unknown) =>
      typeof value === "string" &&
      /^\d{4}-\d{2}-\d{2}$/.test(value) &&
      !Number.isNaN(Date.parse(value + "T00:00:00Z"));

    const from = isDate(body.from) ? body.from : new Date().toISOString().slice(0, 10);
    const defaultTo = new Date(Date.now() + 365 * 86400000).toISOString().slice(0, 10);
    const to = isDate(body.to) ? body.to : defaultTo;
    const span = (Date.parse(to + "T00:00:00Z") - Date.parse(from + "T00:00:00Z")) / 86400000;

    if (span < 0 || span > 370) return json({ error: "Choose a release-date range of 1 to 370 days." }, 400);

    const startPage = Number.isInteger(body.start_page)
      ? Math.min(500, Math.max(1, Number(body.start_page)))
      : 1;
    const pageCount = Math.min(5, Math.max(1, Number.isInteger(body.pages) ? Number(body.pages) : 5));
    const endPage = Math.min(500, startPage + pageCount - 1);
    const apiKey = selectedKey;
    const collected: Movie[] = [];
    let totalResults = 0;
    let totalPages = 0;
    let lastPageFetched = startPage - 1;

    for (let page = startPage; page <= endPage; page++) {
      const params = new URLSearchParams({
        api_key: apiKey,
        language: "en-US",
        region: "IN",
        with_release_type: "3|2",
        "release_date.gte": from,
        "release_date.lte": to,
        sort_by: "release_date.asc",
        include_adult: "false",
        include_video: "false",
        page: String(page),
      });

      const upstream = await cachedTmdbFetch("https://api.themoviedb.org/3/discover/movie?" + params.toString());
      const payload = await upstream.json().catch(() => ({}));

      if (!upstream.ok) {
        const message = "Movie provider request failed.";
        return json({
          error: `TMDB API error (${upstream.status}): ${message}`,
          tmdb_status: upstream.status,
          tmdb_code: payload.status_code || null,
        }, 502);
      }

      if (page === startPage) {
        totalResults = Number(payload.total_results || 0);
        totalPages = Number(payload.total_pages || 0);
      }

      const results = Array.isArray(payload.results) ? payload.results : [];
      for (const item of results) {
        if (!item || !Number.isInteger(item.id) || !isDate(item.release_date)) continue;
        collected.push({
          id: item.id,
          title: String(item.title || item.original_title || "Untitled"),
          original_title: String(item.original_title || item.title || "Untitled"),
          overview: String(item.overview || ""),
          poster_path: item.poster_path || null,
          backdrop_path: item.backdrop_path || null,
          release_date: item.release_date,
          original_language: String(item.original_language || ""),
          genre_ids: Array.isArray(item.genre_ids) ? item.genre_ids : [],
          vote_average: Number(item.vote_average || 0),
          vote_count: Number(item.vote_count || 0),
        });
      }

      lastPageFetched = page;
      if (page >= totalPages) break;
    }

    const unique = new Map<number, Movie>();
    for (const movie of collected) {
      if (!unique.has(movie.id)) unique.set(movie.id, movie);
    }

    const results = Array.from(unique.values()).sort((a, b) =>
      a.release_date.localeCompare(b.release_date) || a.title.localeCompare(b.title)
    );

    return json({
      region: "IN",
      release_types: ["theatrical", "limited_theatrical"],
      from,
      to,
      results,
      total_results: totalResults,
      total_pages: totalPages,
      pages_fetched: Math.max(0, lastPageFetched - startPage + 1),
      next_page: lastPageFetched < totalPages ? lastPageFetched + 1 : null,
      has_more: lastPageFetched < totalPages,
      source: "TMDB",
      fetched_at: new Date().toISOString(),
    });
  } catch (error) {
    console.error("tmdb-calendar request failed");
    return json({ error: "The India theatrical release calendar is temporarily unavailable. Please try again." }, 500);
  }
});

function json(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}
