import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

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

    if (settingsError) return json({ error: "Could not load your TMDB settings." }, 500);
    if (!settings?.api_key) return json({ error: "Add your TMDB API Key in Account → TMDB first." }, 400);

    const body = await req.json().catch(() => ({}));
    const query = typeof body.query === "string" ? body.query.trim() : "";
    if (query.length < 2 || query.length > 100) return json({ results: [] });

    const params = new URLSearchParams({
      api_key: settings.api_key.trim(),
      query,
      include_adult: "false",
      language: "en-US",
      page: "1",
    });
    if (Number.isInteger(body.year) && Number(body.year) >= 1870 && Number(body.year) <= 2100) {
      params.set("primary_release_year", String(body.year));
    }

    const upstream = await fetch(`https://api.themoviedb.org/3/search/movie?${params.toString()}`);
    const payload = await upstream.json().catch(() => ({}));
    if (!upstream.ok) {
      const message = String(payload.status_message || "TMDB request failed.");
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
