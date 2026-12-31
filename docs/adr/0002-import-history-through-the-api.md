# Import history through the API

Regular API keys only accept Events up to 7 days old, but trends and Retention need months of history. Imports use a separate, server-only key permission that accepts Events up to 12 months old and follows the same path as any other Event: API, Kafka, worker. Writing directly to PostgreSQL would be faster, but it would bypass validation, deduplication and rollups, and the demo data would no longer exercise the real ingestion path.
