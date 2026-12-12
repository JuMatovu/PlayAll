// Supabase Edge Function: admin-channel-sync
// Allows authorized administrators to remotely update sports channels, health status,
// and verified match streams without shipping an APK update.
// Privileged secrets (SUPABASE_SERVICE_ROLE_KEY) stay strictly on the server.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

interface ChannelUpsertPayload {
  channel_key: string;
  tvg_id?: string | null;
  name: string;
  country_code: string;
  logo_url?: string | null;
  stream_url: string;
  stream_format: "HLS" | "DASH" | "PROGRESSIVE";
  is_active: boolean;
  health_status?: "HEALTHY" | "DEGRADED" | "OFFLINE" | "UNKNOWN";
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") {
    return new Response(JSON.stringify({ error: "Method not allowed" }), { status: 405 });
  }

  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const authHeader = req.headers.get("Authorization") ?? "";

  if (!supabaseUrl || !serviceRoleKey || !authHeader.startsWith("Bearer ")) {
    return new Response(JSON.stringify({ error: "Unauthorized" }), { status: 401 });
  }

  const adminClient = createClient(supabaseUrl, serviceRoleKey);
  const jwt = authHeader.replace("Bearer ", "").trim();
  const { data: userRes, error: authErr } = await adminClient.auth.getUser(jwt);
  if (authErr || !userRes?.user) {
    return new Response(JSON.stringify({ error: "Invalid user session" }), { status: 401 });
  }

  const { data: adminRecord } = await adminClient
    .from("admin_users")
    .select("user_id")
    .eq("user_id", userRes.user.id)
    .maybeSingle();

  const isJwtAdmin = userRes.user.app_metadata?.role === "admin";
  if (!adminRecord && !isJwtAdmin) {
    return new Response(JSON.stringify({ error: "Admin privileges required" }), { status: 403 });
  }

  const body = (await req.json()) as { channels: ChannelUpsertPayload[] };
  if (!Array.isArray(body?.channels) || body.channels.length === 0) {
    return new Response(JSON.stringify({ error: "channels array required" }), { status: 400 });
  }

  const sanitized = body.channels
    .filter((c) => c.stream_url.startsWith("https://"))
    .map((c) => ({
      channel_key: c.channel_key,
      tvg_id: c.tvg_id ?? null,
      name: c.name,
      country_code: c.country_code,
      logo_url: c.logo_url ?? null,
      stream_url: c.stream_url,
      stream_format: c.stream_format,
      is_active: c.is_active,
      updated_at: new Date().toISOString(),
    }));

  const { data: upserted, error: upsertErr } = await adminClient
    .from("sports_channels")
    .upsert(sanitized, { onConflict: "channel_key" })
    .select("id, channel_key");

  if (upsertErr) {
    return new Response(JSON.stringify({ error: upsertErr.message }), { status: 500 });
  }

  return new Response(JSON.stringify({ updated: upserted?.length ?? 0 }), {
    headers: { "Content-Type": "application/json" },
  });
});
