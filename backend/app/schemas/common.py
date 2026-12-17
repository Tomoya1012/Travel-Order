from decimal import Decimal
from typing import Annotated

from pydantic import BaseModel, ConfigDict, Field

Days = Annotated[Decimal, Field(max_digits=10, decimal_places=3)]
NonNegativeDays = Annotated[Decimal, Field(ge=Decimal("0"), max_digits=10, decimal_places=3)]


class StrictModel(BaseModel):
    model_config = ConfigDict(extra="forbid", str_strip_whitespace=True)
