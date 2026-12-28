export class ApiError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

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
      signal: key ? AbortSignal.timeout(15000) : undefined,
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
    if (typeof data?.error === "string")
      throw new ApiError(res.status, data.error);
    throw Error("操作失败，请检查输入或刷新数据");
  }
  return data;
}
