"""SQLAlchemy ORM domain models for ArgusLens."""

from __future__ import annotations

import datetime
import uuid

from sqlalchemy import (
    JSON,
    Column,
    DateTime,
    Float,
    ForeignKey,
    Integer,
    String,
)
from sqlalchemy.orm import relationship

from database.session import Base


def _uuid() -> str:
    return str(uuid.uuid4())


class User(Base):
    __tablename__ = "users"

    id = Column(String, primary_key=True, default=_uuid)
    username = Column(String, unique=True, index=True, nullable=False)
    email = Column(String, unique=True, index=True, nullable=True)
    hashed_password = Column(String, nullable=True)
    role = Column(String, default="user", nullable=False)
    created_at = Column(DateTime, default=datetime.datetime.utcnow, nullable=False)

    health_profile = relationship(
        "HealthProfile", back_populates="user", uselist=False, lazy="selectin"
    )


class HealthProfile(Base):
    __tablename__ = "health_profiles"

    id = Column(String, primary_key=True, default=_uuid)
    user_id = Column(String, ForeignKey("users.id"), nullable=True)

    age = Column(Integer, default=0)
    height = Column(Float, default=0.0)
    weight = Column(Float, default=0.0)
    blood_type = Column(String, default="")
    gender = Column(String, default="")

    chronic_diseases = Column(JSON, default=list)
    allergies = Column(JSON, default=list)
    active_medications = Column(JSON, default=list)

    iop_calibration = Column(Float, default=15.0)
    glucose_calibration = Column(Float, default=1.0)
    daily_water_intake = Column(Integer, default=0)

    # Hastane idari kaydi (kimlik, sigorta, acil yakini, hekim, yasam tarzi)
    admin_record = Column(JSON, default=dict)

    visit_history = Column(JSON, default=list)
    prescriptions = Column(JSON, default=list)
    lab_results = Column(JSON, default=list)

    updated_at = Column(
        DateTime,
        default=datetime.datetime.utcnow,
        onupdate=datetime.datetime.utcnow,
        nullable=False,
    )

    user = relationship("User", back_populates="health_profile", lazy="selectin")


class Detection(Base):
    __tablename__ = "detections"

    id = Column(String, primary_key=True, default=_uuid)
    label = Column(String, index=True, nullable=False)
    confidence = Column(Float, default=0.0)
    bbox = Column(JSON, default=list)
    frame_id = Column(String, index=True, nullable=True)
    source = Column(String, default="lens")
    detection_metadata = Column(JSON, default=dict)
    created_at = Column(DateTime, default=datetime.datetime.utcnow, nullable=False)
