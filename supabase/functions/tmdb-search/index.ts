import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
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
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  try {
    const authHeader = req.headers.get("Authorization");
    if (!authHeader) return json({ error: "Sign in to use TMDB search." }, 401);

    const supabase = createClient(
      Deno.env.get("SUPABASE_URL")!,
      Deno.env.get("SUPABASE_ANON_KEY")!,
      {
        global: { headers: { Authorization: authHeader } },
        auth: { persistSession: false, autoRefreshToken: false },
      },
    );

    const { data: userData, error: userError } = await supabase.auth.getUser();
    if (userError || !userData.user) return json({ error: "Your session has expired. Sign in again." }, 401);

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
    const quota = await server.rpc("dct_tmdb_allow", {p_user:userData.user.id,p_cost:1});
    if (quota.error) return json({error:"Movie service temporarily unavailable."},503);
    if (quota.data !== true) return json({error:"Too many movie requests. Please try again later."},429);

    const body = await req.json().catch(() => ({}));
    const query = typeof body.query === "string" ? body.query.trim() : "";
    if (query.length < 2 || query.length > 100) return json({ results: [] });

    const params = new URLSearchParams({
      api_key: selectedKey,
      query,
      include_adult: "false",
      language: "en-US",
      page: "1",
    });
    if (Number.isInteger(body.year) && Number(body.year) >= 1870 && Number(body.year) <= 2100) {
      params.set("primary_release_year", String(body.year));
    }

    const upstream = await cachedTmdbFetch(`https://api.themoviedb.org/3/search/movie?${params.toString()}`);
    const payload = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const message = "Movie provider request failed.";
      // Return an application-level error so the client can display TMDB's actual reason.
      return json({
        error: `TMDB API error (${upstream.status}): ${message}`,
        tmdb_status: upstream.status,
        tmdb_code: payload.status_code || null,
      });
    }

    return json({
      results: Array.isArray(payload.results) ? payload.results.slice(0, 8) : [],
      page: payload.page || 1,
      total_results: payload.total_results || 0,
    });
  } catch (_error) {
    return json({ error: "TMDB search is temporarily unavailable. Try again." }, 500);
  }
});

function json(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}
