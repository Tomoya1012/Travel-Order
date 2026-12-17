from datetime import date, datetime
from zoneinfo import ZoneInfo

MANILA = ZoneInfo("Asia/Manila")


def now_manila() -> datetime:
    return datetime.now(MANILA)


def today_manila() -> date:
    return now_manila().date()


def calendar_year_manila(moment: datetime | None = None) -> int:
    value = moment or now_manila()
    if value.tzinfo is None:
        value = value.replace(tzinfo=MANILA)
    return value.astimezone(MANILA).year
