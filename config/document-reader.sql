-- Run once as administrator via psql variables; never from the Spring app.
CREATE ROLE :"reader_role" LOGIN PASSWORD :'reader_password'
 NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOREPLICATION NOBYPASSRLS;
GRANT CONNECT ON DATABASE :"database" TO :"reader_role";
GRANT USAGE ON SCHEMA public TO :"reader_role";
GRANT SELECT ON public.naver_news_documents,public.naver_news_symbols,
 public.naver_news_search_snapshots,public.dart_disclosures,public.dart_corporations TO :"reader_role";
