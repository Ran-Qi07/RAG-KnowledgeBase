"""RAG Python AI 服务配置。

所有配置从环境变量 / .env 文件读取（pydantic-settings），
与 Java 后端通过 INTERNAL_TOKEN 做服务间认证。
"""

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    """服务配置项，字段名与 .env 中的大写变量一一对应。"""

    model_config = SettingsConfigDict(env_file=".env", env_file_encoding="utf-8", extra="ignore")

    # 服务监听
    host: str = "127.0.0.1"
    port: int = 8000

    # 服务间认证令牌
    internal_token: str = "local-dev-token"

    # Elasticsearch
    es_url: str = "https://127.0.0.1:9200"
    es_username: str = "root"
    es_password: str = ""
    es_ca_cert: str = ""
    es_index: str = "rag-chunks"

    # Redis
    redis_host: str = "127.0.0.1"
    redis_port: int = 6379
    redis_password: str = ""
    stream_ingestion_requests: str = "rag:ingestion:requests"
    stream_ingestion_events: str = "rag:ingestion:events"
    consumer_group: str = "rag-ai"

    # DeepSeek
    deepseek_api_key: str = ""
    deepseek_base_url: str = "https://api.deepseek.com"
    deepseek_model: str = "deepseek-flash"
    deepseek_timeout: int = 120

    # 智谱
    zhipu_api_key: str = ""
    zhipu_base_url: str = "https://open.bigmodel.cn/api/paas/v4"
    embedding_model: str = "embedding-3"
    embedding_dims: int = 1024
    rerank_model: str = "rerank"

    # 分块
    chunk_size: int = 600
    chunk_overlap: int = 100


settings = Settings()
