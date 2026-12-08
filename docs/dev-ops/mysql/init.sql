-- Docker 新数据卷按依赖顺序初始化；历史文章归档由站主建号后自行导入。
SOURCE /opt/personal-site/sql/00_create_personal_site.sql;
USE personal_site;
SOURCE /opt/personal-site/sql/personal_site_v1_7_tables.sql;
SOURCE /opt/personal-site/sql/02_reader_discussion.sql;
SOURCE /opt/personal-site/sql/03_reading_metrics.sql;
SOURCE /opt/personal-site/sql/04_studio_ai.sql;
SOURCE /opt/personal-site/sql/05_studio_ai_model.sql;
SOURCE /opt/personal-site/sql/06_article_comments_default_open.sql;
SOURCE /opt/personal-site/sql/07_studio_ai_attachments.sql;
SOURCE /opt/personal-site/sql/08_studio_ai_tasks.sql;
