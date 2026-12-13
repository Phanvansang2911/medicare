import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import ReactMarkdown from 'react-markdown';
import remarkGfm from 'remark-gfm';
import '../styles/ai-assistant.css';

const MAX_QUESTION_LENGTH = 1200;
const QUICK_QUESTIONS = [
  'Bạn giúp được gì?',
  'MediCare có những chuyên khoa nào?',
  'Hệ thống có bao nhiêu bác sĩ?',
  'Bác sĩ nào còn lịch trống ngày mai?',
  'Tôi có lịch khám nào?',
  'Hướng dẫn đặt lịch khám',
  'Quy định đặt lịch',
  'Cách hủy lịch khám',
  'Tăng huyết áp là gì?'
];

function getUniqueCitationFiles(sources) {
  const files = new Map();
  for (const source of Array.isArray(sources) ? sources : []) {
    const fileName = typeof source?.fileName === 'string' && source.fileName.trim()
      ? source.fileName.trim()
      : 'Tài liệu tham khảo';
    const key = fileName.toLocaleLowerCase('vi');
    if (!files.has(key)) files.set(key, { fileName, pages: [] });
    const page = source?.pageNumber;
    if (page != null && String(page).trim()) {
      const pageText = String(page).trim();
      if (!files.get(key).pages.includes(pageText)) files.get(key).pages.push(pageText);
    }
  }
  return Array.from(files.values(), file => ({
    fileName: file.fileName,
    pageNumber: file.pages.length > 0 ? file.pages.join(', ') : null,
  }));
}
function getErrorMessage(error) {
  const status = error?.response?.status;
  if (status === 401 || status === 403) return 'Phiên đăng nhập đã hết hạn hoặc bạn không có quyền. Vui lòng đăng nhập lại.';
  if (status === 400) return error?.response?.data?.message || 'Câu hỏi không hợp lệ. Không nhập email, số điện thoại hoặc dữ liệu bệnh án.';
  if (status === 429) return 'Dịch vụ AI đang giới hạn số lượt hỏi. Vui lòng thử lại sau.';
  if (status === 503) return 'Gemini đang quá tải, không phải lỗi tài khoản MediCare. Bạn có thể thử lại sau.';
  if (status === 504 || error?.code === 'ECONNABORTED') return 'Gemini phản hồi quá lâu. Hãy thử lại khi dịch vụ ổn định hơn.';
  if (status === 502) return 'Không kết nối được Gemini. Vui lòng thử lại sau.';
  return 'Không thể gửi câu hỏi. Vui lòng kiểm tra kết nối và thử lại.';
}

export default function AiAssistant() {
  const [question, setQuestion] = useState('');
  const [messages, setMessages] = useState([]);
  const [conversationContext, setConversationContext] = useState(null);
  const [isSending, setIsSending] = useState(false);
  const [elapsedSeconds, setElapsedSeconds] = useState(0);
  const threadRef = useRef(null);
  const controllerRef = useRef(null);
  const sequenceRef = useRef(0);
  const isLoggedIn = Boolean(localStorage.getItem('token'));

  useEffect(() => {
    if (threadRef.current) {
      threadRef.current.scrollTop = threadRef.current.scrollHeight;
    }
  }, [messages, isSending]);

  useEffect(() => {
    if (!isSending) return undefined;
    const startedAt = Date.now();
    const timerId = window.setInterval(() => {
      setElapsedSeconds(Math.floor((Date.now() - startedAt) / 1000));
    }, 1000);
    return () => window.clearInterval(timerId);
  }, [isSending]);

  useEffect(() => () => controllerRef.current?.abort(), []);

  function resetConversation() {
    if (isSending) return;
    setMessages([]);
    setQuestion('');
    setConversationContext(null);
    setElapsedSeconds(0);
  }
  async function sendQuestion(event) {
    event.preventDefault();
    const text = question.trim();
    if (!isLoggedIn || isSending || text.length < 3 || text.length > MAX_QUESTION_LENGTH) return;

    const id = ++sequenceRef.current;
    const controller = new AbortController();
    controllerRef.current = controller;
    setMessages(previous => [...previous, { id: `user-${id}`, role: 'user', text }]);
    setQuestion('');
    setElapsedSeconds(0);
    setIsSending(true);

    try {
      const { data } = await axiosClient.post('/ai/ask', {
        question: text,
        context: conversationContext,
      }, {
        signal: controller.signal,
        timeout: 40000,
      });
      if (controller.signal.aborted) return;
      setConversationContext(data?.context ?? null);
      setMessages(previous => [...previous, {
        id: `assistant-${id}`,
        role: 'assistant',
        text: typeof data?.answer === 'string' ? data.answer : 'Không có câu trả lời.',
        grounded: data?.grounded === true,
        answerType: data?.answerType || 'MEDICAL_RAG',
        sources: Array.isArray(data?.sources) ? data.sources : [],
      }]);
    } catch (error) {
      if (controller.signal.aborted || error?.code === 'ERR_CANCELED') return;
      setMessages(previous => [...previous, {
        id: `error-${id}`,
        role: 'error',
        text: getErrorMessage(error),
        retryQuestion: text,
      }]);
    } finally {
      if (!controller.signal.aborted) {
        setIsSending(false);
        controllerRef.current = null;
      }
    }
  }

  return (
    <section className="mc-ai" aria-label="Trợ lý kiến thức y khoa MediCare">
      <div className="mc-ai__container">
        <div className="mc-ai__heading">
          <div className="mc-ai__eyebrow"><span className="mc-ai__eyebrow-dot" /> MEDICARE V2 / AI KNOWLEDGE</div>
          <h1>Trợ lý thông minh <span>AI MediCare</span></h1>
          <p>Hỗ trợ sử dụng MediCare, hướng dẫn lịch khám và tra cứu kiến thức sức khỏe.</p>
        </div>

        <div className="mc-ai__notice" role="note">
          <span className="mc-ai__notice-icon" aria-hidden="true">i</span>
          <div>
            <strong>Thông tin tham khảo, không thay thế bác sĩ.</strong>
            <p>Không nhập họ tên, số điện thoại, email, bệnh án hoặc dữ liệu cá nhân. Khi có dấu hiệu nguy hiểm, hãy đến cơ sở y tế hoặc gọi cấp cứu.</p>
          </div>
        </div>

        <div className="mc-ai__shell">
          <div className="mc-ai__toolbar">
            <div className="mc-ai__agent">
              <span className="mc-ai__agent-mark" aria-hidden="true">✦</span>
              <div><strong>AI MediCare Assistant</strong><small>Hỗ trợ hệ thống và kiến thức y khoa</small></div>
            </div>
            <div className="flex items-center gap-3">
              <span className="mc-ai__status"><span /> Hybrid AI · MediCare</span>
              <button
                type="button"
                className="mc-ai__suggestion"
                onClick={resetConversation}
                disabled={isSending}
              >
                Cuộc trò chuyện mới
              </button>
            </div>
          </div>

          <div className="mc-ai__thread" ref={threadRef} aria-label="Nội dung hội thoại" aria-live="polite">
            {messages.length === 0 && (
              <div className="mc-ai__empty">
                <span className="mc-ai__empty-icon" aria-hidden="true">✦</span>
                <h2>AI MediCare có thể giúp gì cho bạn?</h2>
                <p>Khám phá kiến thức sức khỏe từ kho tài liệu tham khảo của MediCare. Nội dung đang trong giai đoạn thử nghiệm, chưa được chuyên gia y tế phê duyệt và không thay thế tư vấn của bác sĩ.</p>
                {isLoggedIn && (
                  <div className="flex flex-wrap justify-center gap-2 mt-4">
                    {QUICK_QUESTIONS.map(item => (
                      <button
                        key={item}
                        className="mc-ai__suggestion"
                        type="button"
                        onClick={() => setQuestion(item)}
                      >
                        {item}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            )}
            {messages.map(item => (
              <div key={item.id} className={`mc-ai__message mc-ai__message--${item.role}`}>
                {item.role !== 'user' && <span className="mc-ai__message-avatar" aria-hidden="true">✦</span>}
                <div className="mc-ai__bubble">
                  <div className={item.role === 'assistant' ? 'mc-ai__answer mc-ai__answer--markdown' : 'mc-ai__answer'}>
                    {item.role === 'assistant' ? (
                      <ReactMarkdown
                        remarkPlugins={[remarkGfm]}
                        skipHtml
                        components={{
                          a: ({ children }) => <span>{children}</span>,
                          img: () => null,
                        }}
                      >
                        {item.text}
                      </ReactMarkdown>
                    ) : item.text}
                  </div>
                  {item.role === 'error' && item.retryQuestion && (
                    <button type="button" className="mc-ai__retry" disabled={isSending}
                      onClick={() => setQuestion(item.retryQuestion)}>
                      Nhập lại câu hỏi
                    </button>
                  )}
                  {item.role === 'assistant' && item.answerType === 'LIVE_DATA' && (
                    <div className="mc-ai__evidence">
                      <span className="mc-ai__evidence-ok">
                        Dữ liệu thực tế MediCare
                      </span>
                    </div>
                  )}
                  {item.role === 'assistant' && item.answerType === 'SYSTEM_GUIDE' && (
                    <div className="mc-ai__evidence">
                      <span className="mc-ai__evidence-ok">
                        Hướng dẫn hệ thống MediCare
                      </span>
                    </div>
                  )}
                  {item.role === 'assistant' && (!item.answerType || item.answerType === 'MEDICAL_RAG') && (
                    <div className="mc-ai__evidence">
                      <span className={item.grounded && item.sources.length > 0 ? 'mc-ai__evidence-ok' : 'mc-ai__evidence-empty'}>
                        {item.grounded && item.sources.length > 0 ? 'Có nguồn tham khảo' : 'Chưa có nguồn xác minh'}
                      </span>
                      {item.sources.length > 0 && (
                        <ul className="mc-ai__sources" aria-label="Tài liệu nguồn">
                          {getUniqueCitationFiles(item.sources).map((source, index) => (
                            <li key={`${item.id}-${index}`}>
                              <span aria-hidden="true">▤</span>
                              <span>{source.fileName || 'Tài liệu tham khảo'}{source.pageNumber != null ? ` · Trang ${source.pageNumber}` : ''}</span>
                            </li>
                          ))}
                        </ul>
                      )}
                    </div>
                  )}
                </div>
              </div>
            ))}
            {isSending && (
              <div className="mc-ai__message mc-ai__message--assistant" role="status">
                <span className="mc-ai__message-avatar" aria-hidden="true">✦</span>
                <div className="mc-ai__bubble mc-ai__typing">
                  {elapsedSeconds < 12 ? 'Đang xử lý câu hỏi...' :
                    elapsedSeconds < 25 ? 'Đang truy vấn dữ liệu và tổng hợp câu trả lời...' :
                      'Hệ thống đang phản hồi chậm...'}
                  <span className="mc-ai__elapsed"> {elapsedSeconds}s</span>
                </div>
              </div>
            )}
          </div>

          {!isLoggedIn ? (
            <div className="mc-ai__login-required">
              <span>Đăng nhập để sử dụng trợ lý AI.</span>
              <Link to="/login">Đăng nhập</Link>
            </div>
          ) : (
            <form className="mc-ai__composer" onSubmit={sendQuestion}>
              <label htmlFor="mc-ai-question" className="mc-ai__input-label">Câu hỏi của bạn</label>
              <div className="mc-ai__composer-row">
                <textarea
                  id="mc-ai-question"
                  value={question}
                  onChange={event => setQuestion(event.target.value)}
                  onKeyDown={event => {
                    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                      event.preventDefault();
                      if (!isSending && question.trim().length >= 3) event.currentTarget.form?.requestSubmit();
                    }
                  }}
                  maxLength={MAX_QUESTION_LENGTH}
                  rows={2}
                  placeholder="Hỏi về MediCare hoặc kiến thức sức khỏe..."
                  disabled={isSending}
                />
                <button type="submit" disabled={isSending || question.trim().length < 3}>
                  {isSending ? 'Đang hỏi...' : 'Gửi câu hỏi'}
                </button>
              </div>
              <div className="mc-ai__composer-footnote">
                <span>Enter để gửi · Shift + Enter để xuống dòng</span>
                <span>{question.length}/{MAX_QUESTION_LENGTH}</span>
              </div>
            </form>
          )}
        </div>
      </div>
    </section>
  );
}
