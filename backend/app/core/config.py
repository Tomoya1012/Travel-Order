from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    database_url: str = "postgresql+psycopg://hrmis@localhost:55432/hrmis_leave"
    jwt_secret: str = ""
    jwt_issuer: str = "anda-hrmis-leave"
    jwt_expire_minutes: int = 480
    cookie_secure: bool = False
    cors_origins: str = "http://localhost:5173,http://127.0.0.1:5173"
    seed_admin_username: str = ""
    seed_admin_email: str = ""
    seed_admin_password: str = ""
    mayor_name: str = ""
    vice_mayor_name: str = ""

    model_config = SettingsConfigDict(env_file=".env", extra="ignore", case_sensitive=False)

    @property
    def allowed_origins(self) -> list[str]:
        return [origin.strip() for origin in self.cors_origins.split(",") if origin.strip()]


settings = Settings()
