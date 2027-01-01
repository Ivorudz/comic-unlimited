\set QUIET on
\pset tuples_only on
\pset format unaligned
create or replace function pg_temp.t(n text, ok boolean) returns text language sql as $$ select case when ok then 'ok   ' else 'MAL  ' end || n $$;
-- debe fallar con cualquier error
create or replace function pg_temp.fails(n text, q text) returns text language plpgsql as $$ begin execute q; return 'MAL  '||n||' (no falló)'; exception when others then return 'ok   '||n||' ['||left(sqlerrm,60)||']'; end $$;
create or replace function pg_temp.rows(q text) returns int language plpgsql as $$ declare n int; begin execute q; get diagnostics n = row_count; return n; end $$;
\set A '\'00000000-0000-0000-0000-00000000000a\''
\set B '\'00000000-0000-0000-0000-00000000000b\''
\set C '\'00000000-0000-0000-0000-00000000000c\''
\set D '\'00000000-0000-0000-0000-00000000000d\''
insert into auth.users select ('00000000-0000-0000-0000-00000000000'||x)::uuid from unnest(array['a','b','c','d']) x;
set role authenticated;
set request.jwt.claim.sub=:A; insert into profiles(id,username) values(:A,'ana');
set request.jwt.claim.sub=:B; insert into profiles(id,username) values(:B,'beto');
set request.jwt.claim.sub=:C; insert into profiles(id,username) values(:C,'caro');
set request.jwt.claim.sub=:D; insert into profiles(id,username) values(:D,'dani');
-- A y B amigos; C comunidad con A; D afuera
insert into follows select :D,:D where false;
set request.jwt.claim.sub=:A; insert into follows values(:A,:B);
set request.jwt.claim.sub=:B; insert into follows values(:B,:A);
set request.jwt.claim.sub=:A;
insert into reviews(user_id,comic_key,title,rating,comment,status,pages) values
 (:A,'issue-1','X #1',5,'genial','leido',(select jsonb_agg(jsonb_build_object('page',i,'total',20,'image','00000000-0000-0000-0000-00000000000a/p'||i||'.jpg')) from generate_series(1,5) i)),
 (:A,'issue-2','Y #2',null,null,'quiero',null);
insert into storage.objects(bucket_id,name) select 'paginas','00000000-0000-0000-0000-00000000000a/p'||i||'.jpg' from generate_series(1,6) i;
insert into storage.objects(bucket_id,name) values('paginas','00000000-0000-0000-0000-00000000000a/perfil-x.jpg');
insert into profile_stats(data) values('{}'); insert into activity(verb,title) values('termino','x');
select create_community('Mis amigos','🦸') as com \gset
select code from communities \gset
select pg_temp.t('A ve su comunidad y es dueño',(select count(*)=1 from communities) and owns_community(:'com'));
select pg_temp.t('código de 10', :'code' ~ '^[A-HJ-KM-NP-Z2-9]{10}$');
\echo -- C todavía afuera
set request.jwt.claim.sub=:C;
select pg_temp.t('C no ve perfiles ajenos',(select count(*)=1 from profiles));
select pg_temp.t('C encuentra por usuario exacto',(select count(*)=1 from find_profile(' ANA ')));
select pg_temp.t('C no ve comunidades, comentarios ni archivos',(select count(*) from communities)+(select count(*) from community_members)+(select count(*) from reviews)+(select count(*) from storage.objects)=0);
select pg_temp.t('C feed ajeno vacío',(select count(*)=0 from community_feed(:'com')));
select pg_temp.fails('C código malo','select join_community(''ZZZZ'')');
select pg_temp.t('C mira a qué invita',(select name='Mis amigos' and members=1 from peek_community(lower(:'code'))));
select pg_temp.fails('C se mete a mano',format('insert into community_members values(%L,%L)',:'com',:C));
select pg_temp.fails('C reacciona sin ver','insert into reactions(review_user,comic_key,emoji) values(''00000000-0000-0000-0000-00000000000a'',''issue-1'',''🔥'')');
select pg_temp.t('C entra',join_community(:'code')=:'com');
select pg_temp.t('C entrar dos veces no falla',join_community(:'code')=:'com');
\echo -- C adentro
select pg_temp.t('C ve 1 comentario en el feed (no el que solo está en listas)',(select count(*)=1 and min(username)='ana' from community_feed(:'com')));
select pg_temp.t('C ve 3 imágenes de 5',(select count(*)=3 from community_feed(:'com'), jsonb_array_elements(pages) i where i ? 'image'));
select pg_temp.t('C ve las 5 páginas (texto)',(select jsonb_array_length(pages)=5 from community_feed(:'com')));
select pg_temp.t('C archivos: 3 + foto de perfil',(select count(*)=4 from storage.objects));
select pg_temp.t('C no lee la tabla (ni el estado de listas)',(select count(*)=0 from reviews));
select pg_temp.t('C no ve estadísticas ni actividad',(select count(*) from profile_stats)+(select count(*) from activity)=0);
select pg_temp.t('C por cómic',(select count(*)=1 from community_reviews('issue-1')) and (select count(*)=0 from community_reviews('issue-2')));
select pg_temp.t('C reacciona y responde',pg_temp.rows('insert into reactions(review_user,comic_key,emoji) values(''00000000-0000-0000-0000-00000000000a'',''issue-1'',''🔥'')')=1 and pg_temp.rows('insert into replies(review_user,comic_key,body) values(''00000000-0000-0000-0000-00000000000a'',''issue-1'',''sí'')')=1);
select pg_temp.fails('C no puede echar',format('select kick_from_community(%L,%L)',:'com',:A));
select pg_temp.fails('C no puede sacar comentarios',format('select hide_in_community(%L,%L,''issue-1'')',:'com',:A));
select edit_community(:'com','Hackeada',null); select delete_community(:'com');
select pg_temp.t('C no la renombra ni la borra',(select name='Mis amigos' from communities));
select pg_temp.t('C no renueva el código',renew_community_code(:'com') is null);
select pg_temp.fails('C no cambia miembros','update community_members set owner=true');
select report_in_community(:'com',:A,'issue-1','spoiler');
select pg_temp.t('C no ve denuncias',(select count(*)=0 from community_reports));
\echo -- D afuera, B amigo de A y no miembro
set request.jwt.claim.sub=:D;
select pg_temp.t('D no ve nada',(select count(*) from reviews)+(select count(*) from replies)+(select count(*) from reactions)+(select count(*) from community_feed(:'com'))+(select count(*) from community_reviews('issue-1'))+(select count(*) from storage.objects)=0);
set request.jwt.claim.sub=:B;
select pg_temp.t('B amigo: todo como antes',(select count(*)=2 from reviews) and (select count(*)=7 from storage.objects) and (select count(*)=1 from profile_stats));
select pg_temp.t('B no ve la respuesta de C (no la conoce)',(select count(*)=0 from replies));
\echo -- A administra
set request.jwt.claim.sub=:A;
select pg_temp.t('A ve la denuncia, la respuesta y la reacción',(select count(*)=1 from community_reports) and (select count(*)=1 from replies) and (select count(*)=1 from reactions));
select hide_in_community(:'com',:A,'issue-1');
set request.jwt.claim.sub=:C;
select pg_temp.t('sacado: C no lo ve en ningún lado',(select count(*) from community_feed(:'com'))+(select count(*) from community_reviews('issue-1'))+(select count(*) from replies)=0 and (select count(*)=1 from storage.objects));
set request.jwt.claim.sub=:A; reset role; delete from community_hidden; set role authenticated;
select share_in_community(:'com',false);
set request.jwt.claim.sub=:C;
select pg_temp.t('A deja de mostrar: C no ve',(select count(*) from community_feed(:'com'))+(select count(*) from community_reviews('issue-1'))=0);
set request.jwt.claim.sub=:A; select share_in_community(:'com',true);
select pg_temp.t('A renueva el código',renew_community_code(:'com')<>:'code'); select code from communities \gset
select kick_from_community(:'com',:C);
set request.jwt.claim.sub=:C;
select pg_temp.t('echada: C no ve nada',(select count(*) from communities)+(select count(*) from community_reviews('issue-1'))+(select count(*) from storage.objects)=0);
select pg_temp.fails('C no vuelve a entrar',format('select join_community(%L)',:'code'));
\echo -- progreso guardado en la cuenta
set request.jwt.claim.sub=:B;
select pg_temp.t('vacío',pull_progress(0)->'rows'='[]' and (pull_progress(0)->>'rev')::int=0);
select pg_temp.t('B guarda 3',push_progress(0,'[["lib","issue-1",{"t":"X"}],["lib","issue-2",{"t":"Y"}],["guide","marked",[1,2]]]')=3);
select pg_temp.t('otro teléfono atrasado: -1 y no pisa nada',push_progress(0,'[["lib","issue-1",{"t":"MAL"}]]')=-1 and pull_progress(0)->'rows'->0->2->>'t'='X');
select pg_temp.t('borrar y cambiar',push_progress(3,'[["lib","issue-2",null],["lib","issue-1",{"t":"Z"}]]')=5);
select pg_temp.t('baja solo lo nuevo',jsonb_array_length(pull_progress(3)->'rows')=2 and pull_progress(3)->'rows'->0->2='null' and pull_progress(3)->'rows'->1->2->>'t'='Z');
select pg_temp.t('B repetida en el mismo envío: queda la última',push_progress(5,'[["p","x",1],["p","x",2]]')=7 and pull_progress(5)->'rows'='[["p","x",2]]');
select pg_temp.t('1500 cambios en dos envíos',push_progress(push_progress(7,(select jsonb_agg(jsonb_build_array('hist','s'||i,jsonb_build_object('t',i))) from generate_series(1,1000) i)),(select jsonb_agg(jsonb_build_array('hist','r'||i,1)) from generate_series(1,500) i))=1507);
select pg_temp.t('se baja de a 1000',(pull_progress(0)->>'more')::boolean and jsonb_array_length(pull_progress(0)->'rows')=1000 and jsonb_array_length(pull_progress((pull_progress(0)->>'rev')::bigint)->'rows')=504);
select pg_temp.fails('más de 1000 juntos','select push_progress(1507,(select jsonb_agg(jsonb_build_array(''h'',i::text,1)) from generate_series(1,1001) i))');
select pg_temp.fails('algo enorme','select push_progress(1507,jsonb_build_array(jsonb_build_array(''h'',''x'',repeat(''a'',700000))))');
select pg_temp.fails('B no toca la tabla a mano','select * from progress');
select pull_progress(0)->>'epoch' as ep \gset
set request.jwt.claim.sub=:C;
select pg_temp.t('C no ve lo de B',pull_progress(0)->'rows'='[]');
select forget_progress();
set request.jwt.claim.sub=:B;
select pg_temp.t('lo de B sigue',jsonb_array_length(pull_progress(0)->'rows')=1000);
select forget_progress();
select pg_temp.t('B borra lo suyo: empieza de nuevo',pull_progress(0)->'rows'='[]' and pull_progress(0)->>'epoch'<>:'ep');
\echo -- topes, salida y borrar la cuenta
set request.jwt.claim.sub=:D; select pg_temp.t('D entra sin mostrar lo suyo',join_community(:'code',false)=:'com');
select pg_temp.t('D no muestra lo suyo',(select not shares from community_members where user_id=:D));
insert into storage.objects(bucket_id,name) select 'paginas','00000000-0000-0000-0000-00000000000d/p'||i||'.jpg' from generate_series(1,100) i;
select pg_temp.fails('imagen 101','insert into storage.objects(bucket_id,name) values(''paginas'',''00000000-0000-0000-0000-00000000000d/p101.jpg'')');
select pg_temp.t('cambiar una que ya está',pg_temp.rows('insert into storage.objects(bucket_id,name) values(''paginas'',''00000000-0000-0000-0000-00000000000d/p5.jpg'')')=1);
select pg_temp.fails('subir en carpeta ajena','insert into storage.objects(bucket_id,name) values(''paginas'',''00000000-0000-0000-0000-00000000000a/z.jpg'')');
set request.jwt.claim.sub=:A; select delete_me();
set request.jwt.claim.sub=:D; select pg_temp.t('A borra su cuenta: D queda a cargo',owns_community(:'com') and (select count(*)=1 from community_members));
select leave_community(:'com'); reset role;
select pg_temp.t('sin nadie, se borra',(select count(*)=0 from communities));
select pg_temp.t('esquema 6',cu_schema()=6);
set role anon; set request.jwt.claim.sub='';
select pg_temp.fails('sin cuenta: perfiles','select 1/(select count(*) from profiles)');
select pg_temp.fails('sin cuenta: funciones','select * from find_profile(''ana'')');
select pg_temp.fails('sin cuenta: progreso','select pull_progress(0)');
