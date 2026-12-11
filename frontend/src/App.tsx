import { Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth'
import Layout from './components/Layout'
import AdminPage from './pages/AdminPage'
import ChatPage from './pages/ChatPage'
import DocumentsPage from './pages/DocumentsPage'
import LoginPage from './pages/LoginPage'
import MapPage from './pages/MapPage'
import SemanticMapPage from './pages/SemanticMapPage'

export default function App() {
  const { me, loading } = useAuth()
  if (loading) {
    return (
      <div className="page page-center">
        <div className="spinner-border text-primary" role="status" />
      </div>
    )
  }
  if (!me) return <LoginPage />
  return (
    <Layout>
      <Routes>
        <Route path="/" element={<Navigate to="/documents" replace />} />
        <Route path="/documents" element={<DocumentsPage />} />
        <Route path="/chat" element={<ChatPage />} />
        <Route path="/map" element={<MapPage />} />
        <Route path="/map-semantic" element={<SemanticMapPage />} />
        <Route path="/admin" element={me.role === 'ADMIN' ? <AdminPage /> : <Navigate to="/documents" replace />} />
        <Route path="*" element={<Navigate to="/documents" replace />} />
      </Routes>
    </Layout>
  )
}
