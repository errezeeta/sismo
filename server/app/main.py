"""Servidor de Sismo: entrar con Google, sincronizar y leer un día por dentro."""

from __future__ import annotations

import os
import time
from dataclasses import dataclass, fields
from datetime import date
from urllib.parse import urlencode
from zoneinfo import ZoneInfo, ZoneInfoNotFoundError

import httpx
from fastapi import FastAPI, Header, HTTPException, Query, Response
from fastapi.middleware.gzip import GZipMiddleware
from fastapi.responses import RedirectResponse
from pydantic import BaseModel, Field

from server.app.auth_service import SESSION_TTL_SECONDS, GoogleAuthService
from server.app.google_client import CachedTokenStore, GoogleClient, GoogleError
from server.app.oauth import (
    GOOGLE_DEVICE_SCOPE,
    build_google_authorization_url,
    create_oauth_state,
    verify_oauth_state,
)
from server.app.secret_store import GoogleRefreshTokenSecret
from server.app.sismo import MAX_DAYS, Sismo
from server.app.tokens import sign_token, verify_token

CALLBACK = "sismo://oauth/callback"
RENEW_AFTER_SECONDS = 24 * 60 * 60


@dataclass(frozen=True)
class Settings:
    google_oauth_client_id: str
    google_oauth_client_secret: str
    google_oauth_redirect_uri: str
    google_allowed_email: str
    app_signing_secret: str
    google_cloud_project: str = ""
    google_refresh_token_secret_name: str = ""

    @classmethod
    def from_environment(cls) -> Settings:
        """Cada campo sale de la variable de entorno con su nombre."""
        return cls(**{field.name: os.getenv(field.name.upper(), "") for field in fields(cls)})


class Exchange(BaseModel):
    handoff: str = Field(min_length=1, max_length=4096)
    app_state: str = Field(min_length=16, max_length=128)
    code_verifier: str = Field(min_length=43, max_length=128)


def create_app(settings: Settings | None = None, *, store=None, auth=None, sismo: Sismo | None = None) -> FastAPI:
    settings = settings or Settings.from_environment()
    # Las conexiones con Google se conservan: abrirlas de nuevo cuesta más que la consulta.
    http = httpx.Client(limits=httpx.Limits(max_keepalive_connections=20, keepalive_expiry=240))
    if store is None and settings.google_cloud_project:
        store = GoogleRefreshTokenSecret(
            project_id=settings.google_cloud_project,
            secret_name=settings.google_refresh_token_secret_name,
        )
    configured = store is not None and all(
        (
            settings.google_oauth_client_id,
            settings.google_oauth_client_secret,
            settings.google_oauth_redirect_uri,
            settings.google_allowed_email,
            settings.app_signing_secret,
        )
    )
    if configured:
        store = CachedTokenStore(store)
        google = {
            "client_id": settings.google_oauth_client_id,
            "client_secret": settings.google_oauth_client_secret,
            "http_client": http,
        }
        auth = auth or GoogleAuthService(
            **google,
            redirect_uri=settings.google_oauth_redirect_uri,
            allowed_email=settings.google_allowed_email,
            state_signing_secret=settings.app_signing_secret,
            session_signing_secret=settings.app_signing_secret,
            refresh_token_store=store,
            id_token_verifier=_verify_id_token,
        )
        sismo = sismo or Sismo(GoogleClient(**google, store=store))

    app = FastAPI(title="Sismo", version="1.0.0", docs_url=None, redoc_url=None, openapi_url=None)
    app.add_middleware(GZipMiddleware, minimum_size=1000)

    @app.get("/api/health")
    def health() -> dict[str, bool]:
        return {"configured": configured}

    # --- entrar ----------------------------------------------------------

    def require_configured() -> None:
        if not configured:
            raise HTTPException(503, "not_configured")

    @app.get("/auth/google/start")
    def start(
        app_state: str = Query(min_length=16, max_length=128),
        code_challenge: str = Query(pattern=r"^[A-Za-z0-9_-]{43}$"),
        device: bool = Query(default=False),
    ) -> dict[str, str]:
        require_configured()
        state = create_oauth_state(
            app_state=app_state, code_challenge=code_challenge, secret=settings.app_signing_secret
        )
        url = build_google_authorization_url(
            client_id=settings.google_oauth_client_id,
            redirect_uri=settings.google_oauth_redirect_uri,
            signed_state=state,
            extra_scopes=(GOOGLE_DEVICE_SCOPE,) if device else (),
        )
        return {"authorizationUrl": url, "state": state}

    @app.get("/oauth/google/callback")
    def callback(
        code: str | None = Query(default=None, max_length=4096),
        state: str | None = Query(default=None, max_length=4096),
        error: str | None = Query(default=None, max_length=256),
    ) -> RedirectResponse:
        require_configured()
        if error:
            return _back_to_app({"error": "cancelled"})
        try:
            claims = verify_oauth_state(state or "", secret=settings.app_signing_secret)
            handoff = auth.complete_google_callback(code=code or "", state=state)
        except ValueError as exc:
            raise HTTPException(400, "bad_callback") from exc
        except PermissionError as exc:
            raise HTTPException(403, "not_allowed") from exc
        except RuntimeError as exc:
            raise HTTPException(502, "google_unavailable") from exc
        return _back_to_app({"handoff": handoff, "app_state": claims["app_state"]})

    @app.post("/auth/google/exchange")
    def exchange(body: Exchange) -> dict[str, str]:
        require_configured()
        try:
            return auth.exchange_handoff(**body.model_dump())
        except PermissionError as exc:
            raise HTTPException(403, "not_allowed") from exc
        except ValueError as exc:
            raise HTTPException(400, "bad_handoff") from exc

    # --- datos -----------------------------------------------------------

    def session(authorization: str | None) -> dict:
        require_configured()
        try:
            claims = verify_token(
                (authorization or "").removeprefix("Bearer ").strip(), secret=settings.app_signing_secret
            )
        except ValueError as exc:
            raise HTTPException(401, "bad_session") from exc
        if (
            str(claims.get("email", "")).casefold() != settings.google_allowed_email.casefold()
            or claims.get("scope") != "dashboard"
        ):
            raise HTTPException(403, "not_allowed")
        return claims

    def read(load, timezone: str) -> dict:
        try:
            zone = ZoneInfo(timezone)
        except (ZoneInfoNotFoundError, ValueError, OSError) as exc:
            raise HTTPException(400, "bad_timezone") from exc
        try:
            return load(zone)
        except GoogleError as exc:
            # 409: lo arregla la persona volviendo a conectar. 502: esperar.
            raise HTTPException(502 if exc.code == "google_unavailable" else 409, exc.code) from exc
        except RuntimeError as exc:
            raise HTTPException(502, "google_unavailable") from exc

    @app.get("/v2/sync")
    def sync(
        response: Response,
        timezone: str = Query(min_length=1, max_length=100),
        days: int = Query(default=MAX_DAYS, ge=1, le=MAX_DAYS),
        authorization: str | None = Header(default=None),
    ) -> dict:
        claims = session(authorization)
        payload = read(lambda zone: sismo.sync(zone=zone, days=days), timezone)
        response.headers["Cache-Control"] = "no-store"
        # Usar la app mantiene la sesión viva: no caduca a los 30 días.
        now = int(time.time())
        if now - int(claims.get("iat") or 0) > RENEW_AFTER_SECONDS:
            response.headers["X-Sismo-Session"] = sign_token(
                {**claims, "iat": now, "exp": now + SESSION_TTL_SECONDS}, secret=settings.app_signing_secret
            )
        return payload

    @app.get("/v2/day")
    def day(
        response: Response,
        date: date = Query(),
        timezone: str = Query(min_length=1, max_length=100),
        authorization: str | None = Header(default=None),
    ) -> dict:
        session(authorization)
        response.headers["Cache-Control"] = "no-store"
        try:
            return read(lambda zone: sismo.day(zone=zone, day=date), timezone)
        except ValueError as exc:
            raise HTTPException(400, "bad_date") from exc

    return app


def _back_to_app(query: dict[str, str]) -> RedirectResponse:
    return RedirectResponse(
        f"{CALLBACK}?{urlencode(query)}",
        status_code=303,
        headers={"Cache-Control": "no-store", "Pragma": "no-cache", "Referrer-Policy": "no-referrer"},
    )


def _verify_id_token(token: str, audience: str) -> dict:
    from google.auth.transport.requests import Request
    from google.oauth2 import id_token

    return id_token.verify_oauth2_token(token, Request(), audience=audience)


app = create_app()
