$env:MYSQL_PWD = '31994699'
$exe = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe'
$sql = @"
SET FOREIGN_KEY_CHECKS=0;
DELETE FROM assignment_question;
DELETE FROM answer_record;
DELETE FROM submission;
DELETE FROM assignment;
DELETE FROM chat_message;
DELETE FROM chat_session;
DELETE FROM paper;
DELETE FROM question;
DELETE FROM knowledge;
DELETE FROM class_member;
DELETE FROM school_class;
DELETE FROM user WHERE account LIKE '%smoke%';
SET FOREIGN_KEY_CHECKS=1;
SELECT 'CLEANUP_DONE' AS status;
"@
& $exe --user=app_smart_tutor --host=127.0.0.1 --port=3306 --database=smart_tutor --batch --raw --skip-column-names --execute=$sql 2>$null
Write-Host "cleanup exit=$LASTEXITCODE"
