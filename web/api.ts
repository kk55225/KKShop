export async function api(
  path: string,
  body?: unknown,
  method = body === undefined ? "GET" : "POST",
  key = "",
) {
  let res: Response;
  try {
    res = await fetch("/api/" + path, {
      method,
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer " + (sessionStorage.token || ""),
        ...(key ? { "Idempotency-Key": key } : {}),
      },
      body: JSON.stringify(body),
    });
  } catch {
    throw Error("连接中断，请检查网络后重试");
  }
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    if (res.status === 401 && !path.startsWith("session/")) {
      sessionStorage.removeItem("token");
      location.reload();
    }
    throw Error(data?.error || "操作失败，请检查输入或刷新数据");
  }
  return data;
}
