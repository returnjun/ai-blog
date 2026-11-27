"""回环 SMTP 收件箱。使用 Python 3.8–3.11 自带的 SMTP 服务接收并保存真实 MIME 邮件。"""
import asyncore
import mailbox
import smtpd
import sys
from pathlib import Path


class LocalInbox(smtpd.SMTPServer):
    def __init__(self, directory):
        self.inbox = mailbox.Maildir(directory / "maildir")
        super().__init__(("127.0.0.1", 0), None, decode_data=False)

    def process_message(self, peer, mailfrom, rcpttos, data, **kwargs):
        self.inbox.add(data)
        self.inbox.flush()
        return None


directory = Path(sys.argv[1])
server = LocalInbox(directory)
(directory / "port").write_text(str(server.socket.getsockname()[1]), encoding="ascii")
asyncore.loop()
