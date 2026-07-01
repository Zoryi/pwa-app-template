import { Link } from 'react-router-dom'
import styles from './About.module.css'

export function About() {
  return (
    <div className={styles.container}>
      <h1 className={styles.title}>À propos</h1>

      <div className={styles.section}>
        <h2 className={styles.heading}>Application PWA</h2>
        <p className={styles.text}>
          Cette application a été générée depuis le template PWA App Template.
          Elle utilise React, Capacitor et Vite pour une expérience optimale
          sur Android avec stockage hors ligne natif.
        </p>
      </div>

      <div className={styles.section}>
        <h2 className={styles.heading}>Technologies</h2>
        <p className={styles.text}>
          React 19 — Capacitor 8 — Vite 8 — SQLite natif — APK Android
        </p>
      </div>

      <Link to="/" className={styles.back}>← Retour à l'accueil</Link>
    </div>
  )
}
