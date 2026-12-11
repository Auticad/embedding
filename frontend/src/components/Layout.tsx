import { IconBinaryTree2, IconCompass, IconFiles, IconLogout, IconMessageChatbot, IconSettings } from '@tabler/icons-react'
import type { ReactNode } from 'react'
import { NavLink } from 'react-router-dom'
import { useAuth } from '../auth'

export default function Layout({ children }: { children: ReactNode }) {
  const { me, signOut } = useAuth()
  const link = ({ isActive }: { isActive: boolean }) => 'nav-link' + (isActive ? ' active' : '')
  return (
    <div className="page">
      <header className="navbar navbar-expand-md d-print-none">
        <div className="container-xl">
          <span className="navbar-brand navbar-brand-autodark pe-0 pe-md-3 fw-bold">
            <span className="dot" style={{ background: '#206bc4' }} />
            EMBEDDING
          </span>
          <ul className="navbar-nav flex-row me-auto gap-2">
            <li className="nav-item">
              <NavLink to="/documents" className={link}>
                <IconFiles size={18} className="me-1" /> Documenti
              </NavLink>
            </li>
            <li className="nav-item">
              <NavLink to="/chat" className={link}>
                <IconMessageChatbot size={18} className="me-1" /> Chat
              </NavLink>
            </li>
            <li className="nav-item">
              <NavLink to="/map" className={link}>
                <IconBinaryTree2 size={18} className="me-1" /> Mappa 3D
              </NavLink>
            </li>
            <li className="nav-item">
              <NavLink to="/map-semantic" className={link}>
                <IconCompass size={18} className="me-1" /> Mappa per significato
                <span className="badge bg-yellow-lt ms-1">sperimentale</span>
              </NavLink>
            </li>
            {me?.role === 'ADMIN' && (
              <li className="nav-item">
                <NavLink to="/admin" className={link}>
                  <IconSettings size={18} className="me-1" /> Admin
                </NavLink>
              </li>
            )}
          </ul>
          <div className="d-flex align-items-center gap-3">
            <span className="text-secondary small">
              {me?.username} <span className="badge bg-blue-lt ms-1">{me?.role}</span>
            </span>
            <button className="btn btn-sm btn-outline-secondary" onClick={() => void signOut()}>
              <IconLogout size={16} className="me-1" /> Esci
            </button>
          </div>
        </div>
      </header>
      <div className="page-wrapper">
        <div className="page-body mt-3">
          <div className="container-xl">{children}</div>
        </div>
      </div>
    </div>
  )
}
